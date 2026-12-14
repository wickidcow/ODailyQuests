package com.ordwen.odailyquests.quests.player.progression.storage.yaml;

import com.ordwen.odailyquests.configuration.essentials.Logs;
import com.ordwen.odailyquests.files.implementations.ProgressionFile;
import com.ordwen.odailyquests.quests.player.progression.storage.ProgressionSnapshot;
import com.ordwen.odailyquests.tools.AtomicYamlStore;
import com.ordwen.odailyquests.tools.PluginLogger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.util.Map;

/** Writes immutable progression snapshots, never mutable live player quest maps. */
public class SaveProgressionYAML {

    private final ProgressionFile progressionFile;

    public SaveProgressionYAML(ProgressionFile progressionFile) {
        this.progressionFile = progressionFile;
    }

    /** Invoked by DatabaseManager's ordered progression IO queue. */
    public void saveProgression(ProgressionSnapshot data) {
        synchronized (progressionFile) {
            final FileConfiguration config = progressionFile.getConfig();
            if (!(config instanceof YamlConfiguration yaml)) {
                throw new IllegalStateException("Progression config is not a YAML file");
            }
            writeSnapshot(config, data);
            try {
                AtomicYamlStore.save(yaml, progressionFile.getFile());
                if (Logs.isEnabled()) PluginLogger.info(data.playerName() + "'s data saved.");
            } catch (IOException error) {
                PluginLogger.error("Unable to save player " + data.playerName() + " progression: " + error);
                throw new IllegalStateException("Unable to save progression.yml", error);
            }
        }
    }

    /** Package-private, pure-in-memory writer for YAML round-trip regression tests. */
    static void writeSnapshot(FileConfiguration config, ProgressionSnapshot data) {
        final String uuid = data.playerUuid();
        config.set(uuid, null);
        config.set(uuid + ".timestamp", data.timestamp());
        config.set(uuid + ".achievedQuests", data.achievedQuests());
        config.set(uuid + ".totalAchievedQuests", data.totalAchievedQuests());
        config.set(uuid + ".recentRerolls", data.recentRerolls());

        int index = 1;
        for (ProgressionSnapshot.QuestRow row : data.quests()) {
            final ConfigurationSection quest = config.createSection(uuid + ".quests." + index++);
            quest.set("index", row.questIndex());
            quest.set("category", row.category());
            quest.set("progression", row.advancement());
            quest.set("requiredAmount", row.requiredAmount());
            quest.set("rewardAmount", row.rewardAmount());
            quest.set("selectedRequired", row.selectedRequiredIndex());
            quest.set("isAchieved", row.achieved());
        }

        final ConfigurationSection stats = config.createSection(uuid + ".totalAchievedQuestsByCategory");
        for (Map.Entry<String, Integer> entry : data.totalAchievedByCategory().entrySet()) {
            stats.set(entry.getKey(), entry.getValue());
        }
    }
}
