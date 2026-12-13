package com.ordwen.odailyquests.quests.player.progression.storage;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.configuration.essentials.Database;
import com.ordwen.odailyquests.configuration.essentials.PlayerDataLoadDelay;
import com.ordwen.odailyquests.enums.StorageMode;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.quests.player.progression.storage.sql.SQLManager;
import com.ordwen.odailyquests.quests.player.progression.storage.sql.sqlite.SQLiteManager;
import com.ordwen.odailyquests.quests.player.progression.storage.sql.mysql.MySQLManager;
import com.ordwen.odailyquests.quests.player.progression.storage.yaml.YamlManager;
import com.ordwen.odailyquests.tools.PluginLogger;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.function.BooleanSupplier;

import java.util.Map;

/**
 * Coordinates player saves and following load requests through one ordered queue.
 * The queue owns IO scheduling, leaving Bukkit/player state capture on its
 * event thread and preventing shutdown/reload from closing pending writes.
 */
public class DatabaseManager {

    private final ODailyQuests plugin;
    private final ProgressionWriteQueue io = new ProgressionWriteQueue();
    private final PlayerLoadSessions loadSessions = new PlayerLoadSessions();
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

    /**
     * Called from the player's owning thread. Captures identity once and never
     * accesses player-owned data from the asynchronous IO worker.
     */
    public void loadQuestsForPlayer(Player player) {
        loadQuestsForPlayer(player, true);
    }

    public void loadQuestsForPlayer(Player player, boolean sendStatusMessage) {
        UUID uuid = player.getUniqueId();
        String playerName = player.getName();
        String playerUuid = uuid.toString();
        long ticket = loadSessions.begin(uuid);
        BooleanSupplier stillCurrent = () -> loadSessions.isCurrent(uuid, ticket);

        final Map<String, PlayerQuests> activeQuests = QuestsManager.getActiveQuests();
        final StorageMode mode = Database.getMode();
        final SQLManager sql = sqlManager;
        final YamlManager yaml = yamlManager;

        // All actual DB/YAML reads run on the same ordered IO queue as writes.
        // The delay happens on the player's region scheduler *before* enqueueing,
        // so an old login cannot leave a detached async read after shutdown.
        Runnable dispatch = () -> {
            if (!stillCurrent.getAsBoolean()) return;
            io.submit(() -> {
                if (!stillCurrent.getAsBoolean()) return;
                switch (mode) {
                    case YAML -> yaml.getLoadProgressionYAML().loadPlayerQuests(
                            player, playerName, playerUuid, activeQuests, sendStatusMessage, stillCurrent);
                    case MYSQL, SQLITE -> sql.getLoadProgressionSQL().loadProgression(
                            player, playerName, playerUuid, activeQuests, sendStatusMessage, stillCurrent);
                    default -> PluginLogger.error("Cannot load player quests: invalid storage mode");
                }
            });
        };

        long delayMillis = mode == StorageMode.YAML ? 0 : Math.max(0L, PlayerDataLoadDelay.getDelay());
        if (delayMillis == 0) {
            dispatch.run();
        } else {
            long delayTicks = Math.max(1L, (delayMillis + 49L) / 50L);
            ODailyQuests.morePaperLib.scheduling().entitySpecificScheduler(player)
                    .runDelayed(dispatch, () -> {}, delayTicks);
        }
    }

    public void cancelPendingLoad(UUID uuid) {
        loadSessions.invalidate(uuid);
    }

    public void invalidateAllPendingLoads() {
        loadSessions.invalidateAll();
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
