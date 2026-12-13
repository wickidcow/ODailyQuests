package com.ordwen.odailyquests.quests.player.progression.storage.yaml;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.configuration.essentials.Debugger;
import com.ordwen.odailyquests.quests.player.progression.ProgressionLoader;
import com.ordwen.odailyquests.quests.types.AbstractQuest;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.progression.Progression;
import com.ordwen.odailyquests.quests.player.progression.QuestLoaderUtils;
import com.ordwen.odailyquests.quests.player.progression.storage.RequiredAmountMatcher;
import com.ordwen.odailyquests.files.implementations.ProgressionFile;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

public class LoadProgressionYAML extends ProgressionLoader {

    private final ProgressionFile progressionFile;

    public LoadProgressionYAML(ProgressionFile progressionFile) {
        this.progressionFile = progressionFile;
    }

    /**
     * Called from the ordered progression IO worker. Read only primitive YAML
     * data here; all Player calls, quest selection and status messages happen
     * later on this player's entity scheduler.
     */
    public void loadPlayerQuests(Player player, String playerName, String playerUuid,
                                 Map<String, PlayerQuests> activeQuests,
                                 boolean sendStatusMessage, BooleanSupplier stillCurrent) {
        if (!stillCurrent.getAsBoolean()) return;

        final ConfigurationSection playerSection;
        synchronized (progressionFile) {
            final FileConfiguration config = progressionFile.getConfig();
            playerSection = copyPlayerSection(config.getConfigurationSection(playerUuid));
        }

        ODailyQuests.morePaperLib.scheduling().entitySpecificScheduler(player).run(() -> {
            if (!ODailyQuests.INSTANCE.isEnabled()
                    || !player.isOnline()
                    || !stillCurrent.getAsBoolean()
                    || activeQuests.containsKey(playerName)) return;

            if (playerSection == null) {
                handleNewPlayer(playerName, activeQuests);
            } else {
                loadExistingPlayerData(playerName, activeQuests, player,
                        playerSection, sendStatusMessage);
            }
        }, () -> handlePlayerDisconnected(playerName));
    }

    /** Copies stored primitive fields before releasing the YAML file monitor. */
    static ConfigurationSection copyPlayerSection(ConfigurationSection live) {
        if (live == null) return null;
        org.bukkit.configuration.file.YamlConfiguration snapshot =
                new org.bukkit.configuration.file.YamlConfiguration();
        for (String key : live.getKeys(true)) {
            if (!live.isConfigurationSection(key)) snapshot.set(key, live.get(key));
        }
        return snapshot;
    }

    private void loadExistingPlayerData(
            String playerName,
            Map<String, PlayerQuests> activeQuests,
            Player player,
            ConfigurationSection playerSection,
            boolean sendStatusMessage
    ) {
        Debugger.write("Player " + playerName + " has data in progression file.");

        final long timestamp = playerSection.getLong("timestamp");
        final int achievedQuests = playerSection.getInt("achievedQuests");
        final int totalAchievedQuests = playerSection.getInt("totalAchievedQuests");
        final int recentRerolls = readRecentRerolls(playerSection);

        final StoredPlayerProgression data = new StoredPlayerProgression(
                timestamp,
                achievedQuests,
                totalAchievedQuests,
                recentRerolls
        );

        final Map<String, Integer> totalAchievedQuestsByCategory = new HashMap<>();
        final ConfigurationSection statsSection = playerSection.getConfigurationSection("totalAchievedQuestsByCategory");
        if (statsSection != null) {
            for (String category : statsSection.getKeys(false)) {
                totalAchievedQuestsByCategory.put(category, statsSection.getInt(category));
            }
        }

        if (QuestLoaderUtils.checkTimestamp(data.timestamp())) {
            Debugger.write("Timestamp is too old for player " + playerName + ". " + NEW_QUESTS);
            QuestLoaderUtils.loadNewPlayerQuests(playerName, activeQuests, totalAchievedQuestsByCategory, data.totalAchievedQuests());
            return;
        }

        final LinkedHashMap<AbstractQuest, Progression> quests = loadPlayerQuestsFromConfig(playerName, playerSection);
        if (quests == null) {
            QuestLoaderUtils.loadNewPlayerQuests(playerName, activeQuests, totalAchievedQuestsByCategory, data.totalAchievedQuests());
            return;
        }

        registerLoadedPlayerQuests(player, activeQuests, totalAchievedQuestsByCategory, quests, data, sendStatusMessage);
    }

    /** The writer uses recentRerolls. Older files may have the legacy recentRolls key. */
    static int readRecentRerolls(ConfigurationSection playerSection) {
        if (playerSection.isSet("recentRerolls")) {
            return Math.max(0, playerSection.getInt("recentRerolls"));
        }
        return Math.max(0, playerSection.getInt("recentRolls", 0));
    }

    private LinkedHashMap<AbstractQuest, Progression> loadPlayerQuestsFromConfig(String playerName, ConfigurationSection playerSection) {
        final LinkedHashMap<AbstractQuest, Progression> quests = new LinkedHashMap<>();
        final ConfigurationSection questsSection = playerSection.getConfigurationSection("quests");

        if (questsSection == null) {
            handleMissingQuests(playerName);
            return null;
        }

        for (String key : questsSection.getKeys(false)) {
            final int questIndex = questsSection.getInt(key + ".index");
            final String categoryName = questsSection.getString(key + ".category");
            final int advancement = questsSection.getInt(key + ".progression");
            final int requiredAmount = questsSection.getInt(key + ".requiredAmount");
            final Double rewardAmount = questsSection.isSet(key + ".rewardAmount")
                    ? questsSection.getDouble(key + ".rewardAmount")
                    : null;
            final int selectedRequired = questsSection.getInt(key + ".selectedRequired", -1);

            // schema update check (1 to 2)
            if (requiredAmount == 0) {
                requiredAmountIsZero(playerName);
                return null;
            }

            final boolean isAchieved = questsSection.getBoolean(key + ".isAchieved");

            final AbstractQuest quest = QuestLoaderUtils.findQuest(playerName, categoryName, questIndex, Integer.parseInt(key));
            if (quest == null) {
                Debugger.write("Quest " + questIndex + " does not exist. " + NEW_QUESTS);
                return null;
            }

            if (!RequiredAmountMatcher.matches(quest, requiredAmount)) {
                requiredAmountNotEqual(playerName);
                return null;
            }

            // check if random quest have data
            if (isSelectedRequiredInvalid(quest, selectedRequired, playerName)) return null;

            final double resolvedRewardAmount = resolveRewardAmount(quest, rewardAmount);
            final Progression progression = new Progression(requiredAmount, resolvedRewardAmount, advancement, isAchieved);
            if (selectedRequired != -1) {
                progression.setSelectedRequiredIndex(selectedRequired);
            }

            quests.put(quest, progression);
        }

        return quests;
    }

    /**
     * Resolve the reward amount for a quest.
     *
     * @param quest              the quest to resolve the reward for.
     * @param storedRewardAmount the stored reward amount, if any.
     * @return the resolved reward amount.
     */
    private double resolveRewardAmount(AbstractQuest quest, Double storedRewardAmount) {
        if (storedRewardAmount != null) {
            return storedRewardAmount;
        }

        return quest.getReward().resolveRewardAmount();
    }
}