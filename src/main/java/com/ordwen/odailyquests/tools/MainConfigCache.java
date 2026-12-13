package com.ordwen.odailyquests.tools;

import com.ordwen.odailyquests.ODailyQuests;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;

/**
 * Read-only, reload-aware configuration snapshot for the hot quest paths.
 * Safe for concurrent reads from Folia regions; callers must not mutate it.
 */
public final class MainConfigCache {
    private static volatile FileConfiguration snapshot;

    private MainConfigCache() {}

    public static FileConfiguration get() {
        FileConfiguration current = snapshot;
        if (current != null) return current;
        synchronized (MainConfigCache.class) {
            if (snapshot == null) {
                snapshot = YamlConfiguration.loadConfiguration(
                        new File(ODailyQuests.INSTANCE.getDataFolder(), "config.yml"));
            }
            return snapshot;
        }
    }

    public static synchronized void invalidate() {
        snapshot = null;
    }
}
