package com.ordwen.odailyquests.quests.player.progression.storage.sql;

import com.ordwen.odailyquests.configuration.essentials.Database;
import com.ordwen.odailyquests.configuration.essentials.Debugger;
import com.ordwen.odailyquests.configuration.essentials.Logs;
import com.ordwen.odailyquests.enums.SQLQuery;
import com.ordwen.odailyquests.enums.StorageMode;
import com.ordwen.odailyquests.quests.player.progression.storage.ProgressionSnapshot;
import com.ordwen.odailyquests.tools.PluginLogger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

public class SaveProgressionSQL {

    /* instance of SQLManager */
    private final SQLManager sqlManager;

    /**
     * Constructor.
     *
     * @param sqlManager instance of MySQLManager.
     */
    public SaveProgressionSQL(SQLManager sqlManager) {
        this.sqlManager = sqlManager;
    }

    /** Persist one immutable snapshot on the serialized IO worker. */
    public void saveProgression(ProgressionSnapshot data) {
        if (data == null) {
            PluginLogger.warn("Skipping null player progression snapshot");
            return;
        }
        saveDatas(data);
    }

    private void saveDatas(ProgressionSnapshot data) {
        final String playerName = data.playerName();

        try (final Connection conn = sqlManager.getConnection()) {
            if (conn == null) {
                throw new IllegalStateException("Database connection unavailable for " + playerName);
            }
            saveDatasTransactional(conn, data);
        } catch (SQLException e) {
            PluginLogger.error("Unable to commit player progression for " + playerName + ": " + e);
            throw new IllegalStateException("SQL progression save failed for " + playerName, e);
        }
    }

    private void saveDatasTransactional(Connection conn, ProgressionSnapshot data) throws SQLException {
        final String playerName = data.playerName();
        final String playerUuid = data.playerUuid();
        final long timestamp = data.timestamp();
        final int achievedQuests = data.achievedQuests();
        final int totalAchievedQuests = data.totalAchievedQuests();
        final int recentRerolls = data.recentRerolls();

        List<ProgressionSnapshot.QuestRow> quests = data.quests();
        Map<String, Integer> totalAchievedByCategory = data.totalAchievedByCategory();

        final boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);

        try {
            // 0) Purge old progression data
            final String deleteProgressQuery = (Database.getMode() == StorageMode.MYSQL)
                    ? SQLQuery.MYSQL_DELETE_PROGRESS.getQuery()
                    : SQLQuery.SQLITE_DELETE_PROGRESS.getQuery();

            try (PreparedStatement deleteProgress = conn.prepareStatement(deleteProgressQuery)) {
                deleteProgress.setString(1, playerUuid);
                deleteProgress.executeUpdate();
                Debugger.write("Old progression rows cleared for player " + playerName);
            }

            // 0bis) Purge old category stats
            final String deleteCategoryQuery = (Database.getMode() == StorageMode.MYSQL)
                    ? SQLQuery.MYSQL_DELETE_PLAYER_CATEGORY_STATS.getQuery()
                    : SQLQuery.SQLITE_DELETE_PLAYER_CATEGORY_STATS.getQuery();

            try (PreparedStatement deleteCategory = conn.prepareStatement(deleteCategoryQuery)) {
                deleteCategory.setString(1, playerUuid);
                deleteCategory.executeUpdate();
                Debugger.write("Old category stats cleared for player " + playerName);
            }

            // 1) Save player main data
            final String playerQuery = (Database.getMode() == StorageMode.MYSQL)
                    ? SQLQuery.MYSQL_SAVE_PLAYER.getQuery()
                    : SQLQuery.SQLITE_SAVE_PLAYER.getQuery();

            try (PreparedStatement playerStatement = conn.prepareStatement(playerQuery)) {
                playerStatement.setString(1, playerUuid);
                playerStatement.setLong(2, timestamp);
                playerStatement.setInt(3, achievedQuests);
                playerStatement.setInt(4, totalAchievedQuests);
                playerStatement.setInt(5, recentRerolls);
                playerStatement.executeUpdate();

                Debugger.write("Player " + playerName + " data saved");
            }

            // 2) Save quests progression
            final String progressQuery = (Database.getMode() == StorageMode.MYSQL)
                    ? SQLQuery.MYSQL_SAVE_PROGRESS.getQuery()
                    : SQLQuery.SQLITE_SAVE_PROGRESS.getQuery();

            try (PreparedStatement progressionStatement = conn.prepareStatement(progressQuery)) {
                progressionStatement.setString(1, playerUuid);

                int index = 0;
                for (ProgressionSnapshot.QuestRow row : quests) {
                    progressionStatement.setInt(2, index);
                    progressionStatement.setInt(3, row.questIndex());
                    progressionStatement.setString(4, row.category());
                    progressionStatement.setInt(5, row.advancement());
                    progressionStatement.setInt(6, row.requiredAmount());
                    progressionStatement.setDouble(7, row.rewardAmount());
                    progressionStatement.setBoolean(8, row.achieved());
                    progressionStatement.setInt(9, row.selectedRequiredIndex());

                    progressionStatement.addBatch();

                    Debugger.write("Quest number " + index + " saved for player " + playerName);
                    index++;
                }

                progressionStatement.executeBatch();
                Debugger.write(playerName + " quests progression saved");
            }

            // 3) Save stats by category
            final String categoryQuery = (Database.getMode() == StorageMode.MYSQL)
                    ? SQLQuery.MYSQL_SAVE_PLAYER_CATEGORY_STATS.getQuery()
                    : SQLQuery.SQLITE_SAVE_PLAYER_CATEGORY_STATS.getQuery();

            try (PreparedStatement categoryStatement = conn.prepareStatement(categoryQuery)) {
                categoryStatement.setString(1, playerUuid);

                for (Map.Entry<String, Integer> entry : totalAchievedByCategory.entrySet()) {
                    categoryStatement.setString(2, entry.getKey());
                    categoryStatement.setInt(3, entry.getValue());
                    categoryStatement.addBatch();
                }

                categoryStatement.executeBatch();
                Debugger.write(playerName + "'s category stats saved.");
            }

            conn.commit();
            if (Logs.isEnabled()) {
                PluginLogger.info(playerName + "'s data saved.");
            }

        } catch (SQLException e) {
            conn.rollback();
            Debugger.write("An error occurred while saving player " + playerName + " data (rolled back).");
            Debugger.write(e.getMessage());
            PluginLogger.error("An error occurred while saving player " + playerName + " data.");
            PluginLogger.error(e.getMessage());
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

}
