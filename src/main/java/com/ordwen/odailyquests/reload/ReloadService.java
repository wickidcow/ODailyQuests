package com.ordwen.odailyquests.reload;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.api.events.ODQReloadEvent;
import com.ordwen.odailyquests.configuration.ConfigFactory;
import com.ordwen.odailyquests.configuration.essentials.Debugger;
import com.ordwen.odailyquests.configuration.essentials.ReloadMessage;
import com.ordwen.odailyquests.configuration.integrations.ItemsAdderEnabled;
import com.ordwen.odailyquests.configuration.integrations.NexoEnabled;
import com.ordwen.odailyquests.configuration.integrations.OraxenEnabled;
import com.ordwen.odailyquests.quests.categories.CategoriesLoader;
import com.ordwen.odailyquests.quests.player.PlayerQuests;
import com.ordwen.odailyquests.quests.player.QuestsManager;
import com.ordwen.odailyquests.tools.MainConfigCache;
import com.ordwen.odailyquests.tools.PluginLogger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;

public class ReloadService {

    private final ODailyQuests plugin;
    private final CategoriesLoader categoriesLoader;

    /**
     * Constructor.
     *
     * @param plugin main class instance.
     */
    public ReloadService(ODailyQuests plugin) {
        this.plugin = plugin;
        this.categoriesLoader = plugin.getCategoriesLoader();
    }

    /**
     * Load all quests from connected players, to avoid errors on reload.
     */
    public void loadConnectedPlayerQuests() {
        loadConnectedPlayerQuests(true);
    }

    public void loadConnectedPlayerQuests(boolean sendStatusMessage) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            ODailyQuests.morePaperLib.scheduling().entitySpecificScheduler(player).run(() -> {
                if (player.isOnline()
                        && !QuestsManager.getActiveQuests().containsKey(player.getName())) {
                    plugin.getDatabaseManager().loadQuestsForPlayer(player, sendStatusMessage);
                }
            }, () -> {});
        }
    }

    /**
     * Save all quests from connected players, to avoid errors on reload.
     */
    public void saveConnectedPlayerQuests() {
        final Map<String, PlayerQuests> activeQuests = new HashMap<>(QuestsManager.getActiveQuests());
        final Map<String, PlayerQuests> queued = new HashMap<>();
        for (Map.Entry<String, PlayerQuests> entry : activeQuests.entrySet()) {
            final Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                Debugger.write("Cannot save progression for offline player " + entry.getKey());
                PluginLogger.warn("Unable to save the active in-memory progression for disconnected player " + entry.getKey());
                continue;
            }
            plugin.getDatabaseManager().saveProgressionForPlayer(
                    player.getName(), player.getUniqueId().toString(), entry.getValue());
            queued.put(entry.getKey(), entry.getValue());
        }
        // Keep the live assignment in memory if the old storage rejects a write.
        plugin.getDatabaseManager().flushPendingWrites();
        queued.forEach((name, assignment) -> QuestsManager.getActiveQuests().remove(name, assignment));
    }

    /**
     * Execute all required actions when the command /qadmin reload is performed.
     */
    public void reload() {
        try {
            // Any in-flight old loader must not repopulate the quest map after
            // the reload has captured and reinitialized the player state.
            plugin.getDatabaseManager().invalidateAllPendingLoads();
            // Saving *after* files/database reload loses unsaved player data.
            // Persist to the old store before replacing its configuration and connection pool.
            if (plugin.getDatabaseManager().isReady()) {
                saveConnectedPlayerQuests();
            }

            /* load files */
            plugin.getFilesManager().load();
            ODQReloadEvent.call(plugin, ReloadPhase.FILES_LOADED);

            /* load configurations */
            ConfigFactory.registerConfigs(plugin.getFilesManager());
            MainConfigCache.invalidate();
            ODQReloadEvent.call(plugin, ReloadPhase.CONFIGS_LOADED);

            /* load database */
            plugin.getDatabaseManager().load();
            ODQReloadEvent.call(plugin, ReloadPhase.DATABASE_LOADED);

            /* load quests & interface */
            if ((!ItemsAdderEnabled.isEnabled() || ItemsAdderEnabled.isLoaded())
                    && (!OraxenEnabled.isEnabled() || OraxenEnabled.isLoaded())
                    && (!NexoEnabled.isEnabled() || NexoEnabled.isLoaded())) {

                categoriesLoader.loadCategories();
                plugin.getInterfacesManager().initAllObjects();
                ODQReloadEvent.call(plugin, ReloadPhase.CONTENT_LOADED);
            }

            ODQReloadEvent.call(plugin, ReloadPhase.PLAYERS_SAVED);

            final boolean sendStatusOnReload = ReloadMessage.shouldSendOnReload();
            ODailyQuests.morePaperLib.scheduling().globalRegionalScheduler().runDelayed(() -> {
                loadConnectedPlayerQuests(sendStatusOnReload);
                ODQReloadEvent.call(plugin, ReloadPhase.PLAYERS_LOADED);
            }, 20L);

            ODQReloadEvent.call(plugin, ReloadPhase.RELOAD_COMPLETE);
        } catch (Exception e) {
            PluginLogger.error("An error occurred while reloading the plugin. Please check the logs for details.");
            PluginLogger.error(e.getMessage());
        }
    }
}
