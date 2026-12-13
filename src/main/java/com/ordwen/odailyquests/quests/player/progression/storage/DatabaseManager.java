package com.ordwen.odailyquests.quests.player.progression.storage;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.configuration.essentials.Database;
import com.ordwen.odailyquests.enums.StorageMode;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.player.progression.storage.sql.SQLManager;
import com.ordwen.odailyquests.quests.player.progression.storage.sql.sqlite.SQLiteManager;
import com.ordwen.odailyquests.quests.player.progression.storage.sql.mysql.MySQLManager;
import com.ordwen.odailyquests.quests.player.progression.storage.yaml.YamlManager;
import com.ordwen.odailyquests.tools.PluginLogger;

import java.util.Map;

/**
 * Coordinates player saves and following load requests through one ordered queue.
 * The queue owns IO scheduling, leaving Bukkit/player state capture on its
 * event thread and preventing shutdown/reload from closing pending writes.
 */
public class DatabaseManager {

    private final ODailyQuests plugin;
    private final ProgressionWriteQueue io = new ProgressionWriteQueue();
    private SQLManager sqlManager;
    private YamlManager yamlManager;

    public DatabaseManager(ODailyQuests plugin) {
        this.plugin = plugin;
    }

    public boolean isReady() {
        return sqlManager != null || yamlManager != null;
    }

    public void load() {
        close();
        sqlManager = null;
        yamlManager = null;

        switch (Database.getMode()) {
            case MYSQL -> sqlManager = new MySQLManager();
            case SQLITE -> sqlManager = new SQLiteManager();
            case YAML -> yamlManager = new YamlManager(plugin.getFilesManager().getProgressionFile());
        }
    }

    /**
     * Flush writes before closing a connection pool or reloading progression.yml.
     * A failed save aborts the reload instead of silently replacing player data.
     */
    public void flushPendingWrites() {
        io.drain();
    }

    public void close() {
        flushPendingWrites();
        if (sqlManager != null) {
            sqlManager.close();
        }
    }

    /** Clean plugin disable: drain the same queue used by logout saves. */
    public void shutdown() {
        try {
            io.shutdown();
        } finally {
            if (sqlManager != null) sqlManager.close();
        }
    }

    public void loadQuestsForPlayer(String playerName) {
        loadQuestsForPlayer(playerName, true);
    }

    public void loadQuestsForPlayer(String playerName, boolean sendStatusMessage) {
        final Map<String, PlayerQuests> activeQuests = QuestsManager.getActiveQuests();
        final StorageMode mode = Database.getMode();
        final SQLManager sql = sqlManager;
        final YamlManager yaml = yamlManager;

        // Dispatch load only after all earlier saves have completed.
        io.submit(() -> {
            switch (mode) {
                case YAML -> yaml.getLoadProgressionYAML().loadPlayerQuests(playerName, activeQuests, sendStatusMessage);
                case MYSQL, SQLITE -> sql.getLoadProgressionSQL().loadProgression(playerName, activeQuests, sendStatusMessage);
                default -> PluginLogger.error("Cannot load player quests: invalid storage mode");
            }
        });
    }

    public void saveProgressionForPlayer(String playerName, String playerUuid, PlayerQuests playerQuests) {
        if (playerQuests == null) {
            PluginLogger.warn("No progression available to save for " + playerName);
            return;
        }

        // Capturing from an event owner avoids accessing mutable live maps on IO threads.
        final ProgressionSnapshot snapshot =
                ProgressionSnapshot.capture(playerName, playerUuid, playerQuests);
        final StorageMode mode = Database.getMode();
        final SQLManager sql = sqlManager;
        final YamlManager yaml = yamlManager;
        io.submit(() -> {
            switch (mode) {
                case YAML -> yaml.getSaveProgressionYAML().saveProgression(snapshot);
                case MYSQL, SQLITE -> sql.getSaveProgressionSQL().saveProgression(snapshot);
                default -> PluginLogger.error("Cannot save player quests: invalid storage mode");
            }
        });
    }

    public SQLManager getSqlManager() {
        return sqlManager;
    }

    public YamlManager getYamlManager() {
        return yamlManager;
    }
}
