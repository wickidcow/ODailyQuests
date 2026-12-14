package com.ordwen.odailyquests.files.implementations;

import com.ordwen.odailyquests.ODailyQuests;
import com.ordwen.odailyquests.files.APluginFile;
import com.ordwen.odailyquests.tools.PluginLogger;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;

public class ProgressionFile extends APluginFile {

    public ProgressionFile(ODailyQuests plugin) {
        super(plugin);
    }

    @Override
    public void load() {
        file = new File(plugin.getDataFolder(), "progression.yml");

        if (!file.exists()) {
            plugin.saveResource("progression.yml", false);
            PluginLogger.info("Progression file created.");
        }

        // A malformed file must not be silently interpreted as an empty player
        // database: doing so could overwrite existing progress on the next save.
        config = readConfiguration(file);
        PluginLogger.fine("Progression file successfully loaded (YAML).");
    }
    static YamlConfiguration readConfiguration(File source) {
        YamlConfiguration parsed = new YamlConfiguration();
        try {
            parsed.load(source);
        } catch (Exception error) {
            PluginLogger.error("Refusing to initialize invalid progression.yml: " + error.getMessage());
            throw new IllegalStateException("Invalid progression.yml; restore from a backup before restarting.", error);
        }
        return parsed;
    }

}