package com.ordwen.odailyquests.quests.player.progression.storage.yaml;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoadProgressionYAMLTest {

    @TempDir Path directory;

    @Test
    void restoresCurrentRerollsKeyWrittenByTheSaver() throws IOException {
        Path file = directory.resolve("progression.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("player.recentRerolls", 2);
        yaml.save(file.toFile());

        YamlConfiguration restored = YamlConfiguration.loadConfiguration(file.toFile());
        ConfigurationSection player = restored.getConfigurationSection("player");
        assertEquals(2, LoadProgressionYAML.readRecentRerolls(player));
    }

    @Test
    void prefersCurrentKeyButStillReadsHistoricalSpelling() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("player.recentRolls", 1);
        ConfigurationSection player = yaml.getConfigurationSection("player");
        assertEquals(1, LoadProgressionYAML.readRecentRerolls(player));
        yaml.set("player.recentRerolls", 3);
        assertEquals(3, LoadProgressionYAML.readRecentRerolls(player));
    }

    @Test
    void copiesPlayerYamlBeforeTheBackgroundReadReleasesItsLock() {
        YamlConfiguration original = new YamlConfiguration();
        original.set("player.timestamp", 1L);
        original.set("player.recentRerolls", 2);
        original.set("player.quests.1.category", "tech");
        original.set("player.quests.1.progression", 3);

        var copied = LoadProgressionYAML.copyPlayerSection(
                original.getConfigurationSection("player"));
        original.set("player.quests.1.progression", 99);
        original.set("player.recentRerolls", 6);

        assertEquals(2, copied.getInt("recentRerolls"));
        assertEquals(3, copied.getInt("quests.1.progression"));
        assertEquals("tech", copied.getString("quests.1.category"));
        org.junit.jupiter.api.Assertions.assertNull(
                LoadProgressionYAML.copyPlayerSection(null));
    }

    @Test
    void missingOrInvalidRerollsNeverBecomesNegative() {
        YamlConfiguration yaml = new YamlConfiguration();
        ConfigurationSection player = yaml.createSection("player");
        assertEquals(0, LoadProgressionYAML.readRecentRerolls(player));
        player.set("recentRerolls", -5);
        assertEquals(0, LoadProgressionYAML.readRecentRerolls(player));
    }
}
