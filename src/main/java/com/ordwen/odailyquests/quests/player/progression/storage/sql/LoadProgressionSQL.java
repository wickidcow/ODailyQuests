package com.ordwen.odailyquests.quests.player.progression.storage.sql;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.configuration.essentials.Debugger;
import com.ordwen.odailyquests.configuration.essentials.QuestsPerCategory;
import com.ordwen.odailyquests.enums.SQLQuery;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.player.progression.ProgressionLoader;
import com.ordwen.odailyquests.quests.player.progression.QuestLoaderUtils;
import com.ordwen.odailyquests.quests.player.progression.storage.RequiredAmountMatcher;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.tools.PluginLogger;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * SQL reads happen asynchronously using only the captured player UUID. Player
 * permissions, quest selection, state changes, and status messages are applied
 * later on the player's owning region thread. Old session requests are fenced.
 */
public class LoadProgressionSQL extends ProgressionLoader {

    record StoredQuestRow(int index, String category, int advancement,
                                  int required, Double reward, boolean achieved, int selectedRequired) {}
    record ReadPayload(StoredPlayerProgression player,
                               List<StoredQuestRow> rows, Map<String, Integer> categoryStats) {}

    private final SQLManager sqlManager;

    public LoadProgressionSQL(SQLManager sqlManager) {
        this.sqlManager = sqlManager;
    }

    /** Invoked on the ordered progression IO queue, never a region thread. */
    public void loadProgression(Player player, String playerName, String playerUuid,
                                Map<String, PlayerQuests> activeQuests, boolean sendStatusMessage,
                                BooleanSupplier stillCurrent) {
        if (!stillCurrent.getAsBoolean()) return;
        final ReadPayload stored;
        try {
            stored = readPlayer(playerUuid);
        } catch (SQLException error) {
            // Never replace an existing player's quests with fresh zeroed data
            // when a SQL read fails.
            error(playerName, error.getMessage());
            return;
        }

        ODailyQuests.morePaperLib.scheduling().entitySpecificScheduler(player).run(() -> {
            if (!ODailyQuests.INSTANCE.isEnabled()
                    || !player.isOnline()
                    || !stillCurrent.getAsBoolean()
                    || activeQuests.containsKey(playerName)) return;
            applyStored(player, activeQuests, stored, sendStatusMessage);
        }, () -> handlePlayerDisconnected(playerName));
    }

    /** Read the player row, all quest rows, and category totals on one IO thread. */
    ReadPayload readPlayer(String playerUuid) throws SQLException {
        try (Connection connection = sqlManager.getConnection()) {
            if (connection == null) throw new SQLException("Database connection unavailable");
            final StoredPlayerProgression playerData;
            try (PreparedStatement query = connection.prepareStatement(SQLQuery.LOAD_PLAYER.getQuery())) {
                query.setString(1, playerUuid);
                try (ResultSet rows = query.executeQuery()) {
                    if (!rows.next()) return new ReadPayload(null, List.of(), Map.of());
                    playerData = new StoredPlayerProgression(
                            rows.getLong("player_timestamp"),
                            rows.getInt("achieved_quests"),
                            rows.getInt("total_achieved_quests"),
                            rows.getInt("recent_rerolls"));
                }
            }

            List<StoredQuestRow> quests = new ArrayList<>();
            try (PreparedStatement query = connection.prepareStatement(SQLQuery.LOAD_PROGRESS.getQuery())) {
                query.setString(1, playerUuid);
                try (ResultSet rows = query.executeQuery()) {
                    while (rows.next()) {
                        double rawReward = rows.getDouble("reward_amount");
                        Double reward = rows.wasNull() ? null : rawReward;
                        int selectedRequired = rows.getInt("selected_required");
                        if (rows.wasNull()) selectedRequired = -1;
                        quests.add(new StoredQuestRow(
                                rows.getInt("quest_index"),
                                rows.getString("category"),
                                rows.getInt("advancement"),
                                rows.getInt("required_amount"),
                                reward, rows.getBoolean("is_achieved"), selectedRequired));
                    }
                }
            }

            Map<String, Integer> categories = new HashMap<>();
            try (PreparedStatement query =
                         connection.prepareStatement(SQLQuery.LOAD_PLAYER_CATEGORY_STATS.getQuery())) {
                query.setString(1, playerUuid);
                try (ResultSet rows = query.executeQuery()) {
                    while (rows.next()) {
                        categories.put(rows.getString("category"), rows.getInt("total_achieved_quests"));
                    }
                }
            }
            return new ReadPayload(playerData, List.copyOf(quests), Map.copyOf(categories));
        }
    }

    /** The caller runs on the entity scheduler, never on the SQL worker. */
    private void applyStored(Player player, Map<String, PlayerQuests> activeQuests,
                             ReadPayload stored, boolean sendStatusMessage) {
        final String playerName = player.getName();
        if (stored.player() == null) {
            QuestLoaderUtils.loadNewPlayerQuests(playerName, activeQuests, new HashMap<>(), 0);
            return;
        }

        StoredPlayerProgression data = stored.player();
        Map<String, Integer> categoryStats = stored.categoryStats();
        if (QuestLoaderUtils.checkTimestamp(data.timestamp())) {
            QuestLoaderUtils.loadNewPlayerQuests(
                    playerName, activeQuests, categoryStats, data.totalAchievedQuests());
            return;
        }

        LinkedHashMap<AbstractQuest, Progression> loaded = new LinkedHashMap<>();
        int limit = QuestsPerCategory.getTotalQuestsAmount(player);
        int questId = 1;
        for (StoredQuestRow row : stored.rows()) {
            if (questId > limit) break;
            if (!loadSingleQuestRow(row, playerName, loaded, questId)) {
                QuestLoaderUtils.loadNewPlayerQuests(
                        playerName, activeQuests, categoryStats, data.totalAchievedQuests());
                return;
            }
            questId++;
        }

        if (loaded.isEmpty()) {
            PluginLogger.warn("Player " + playerName
                    + " has no stored quests. New quests will be drawn.");
            QuestLoaderUtils.loadNewPlayerQuests(
                    playerName, activeQuests, categoryStats, data.totalAchievedQuests());
            return;
        }

        Debugger.write("Loaded " + loaded.size() + " quest rows for " + playerName + ".");
        registerLoadedPlayerQuests(
                player, activeQuests, categoryStats, loaded, data, sendStatusMessage);
    }

    private boolean loadSingleQuestRow(StoredQuestRow row, String playerName,
                                       LinkedHashMap<AbstractQuest, Progression> quests, int questId) {
        if (row.required() <= 0) {
            requiredAmountIsZero(playerName);
            return false;
        }
        AbstractQuest quest = QuestLoaderUtils.findQuest(
                playerName, row.category(), row.index(), questId);
        if (quest == null) {
            Debugger.write("Quest " + questId + " not found; drawing fresh quests.");
            return false;
        }
        if (!RequiredAmountMatcher.matches(quest, row.required())) {
            requiredAmountNotEqual(playerName);
            return false;
        }
        if (isSelectedRequiredInvalid(quest, row.selectedRequired(), playerName)) return false;

        double reward = row.reward() != null
                ? row.reward() : quest.getReward().resolveRewardAmount();
        Progression progression = new Progression(
                row.required(), reward, row.advancement(), row.achieved());
        if (row.selectedRequired() != -1) {
            progression.setSelectedRequiredIndex(row.selectedRequired());
        }
        quests.put(quest, progression);
        return true;
    }
}
