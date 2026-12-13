package com.ordwen.odailyquests.quests.player.progression.storage.yaml;

import com.ordwen.odailyquests.quests.player.progression.storage.ProgressionSnapshot;
import com.ordwen.odailyquests.tools.AtomicYamlStore;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SaveProgressionYAMLTest {
    @TempDir Path directory;

    private ProgressionSnapshot snapshot(int rerolls, int progress, List<ProgressionSnapshot.QuestRow> rows) {
        return new ProgressionSnapshot("Tester", "test-uuid", 1234567L, 0, 11, rerolls,
                rows, Map.of("easy", 3));
    }

    @Test
    void atomicYamlRoundTripPreservesQuestsRerollsAndOtherPlayers() throws IOException {
        YamlConfiguration config = new YamlConfiguration();
        config.set("other-uuid.timestamp", 7L);
        var rows = List.of(
                new ProgressionSnapshot.QuestRow(2, "easy", 4, 10, 125.0, false, -1),
                new ProgressionSnapshot.QuestRow(9, "tech", 1, 1, 1000.0, true, 0));
        SaveProgressionYAML.writeSnapshot(config, snapshot(2, 4, rows));

        Path file = directory.resolve("progression.yml");
        AtomicYamlStore.save(config, file.toFile());
        YamlConfiguration restored = YamlConfiguration.loadConfiguration(file.toFile());

        assertEquals(7L, restored.getLong("other-uuid.timestamp"));
        assertEquals(1234567L, restored.getLong("test-uuid.timestamp"));
        assertEquals(2, LoadProgressionYAML.readRecentRerolls(
                restored.getConfigurationSection("test-uuid")));
        assertEquals(4, restored.getInt("test-uuid.quests.1.progression"));
        assertEquals(125.0, restored.getDouble("test-uuid.quests.1.rewardAmount"));
        assertEquals("tech", restored.getString("test-uuid.quests.2.category"));
        assertTrue(restored.getBoolean("test-uuid.quests.2.isAchieved"));
        assertEquals(3, restored.getInt("test-uuid.totalAchievedQuestsByCategory.easy"));

        // Rewriting one player must replace that player's obsolete quest rows only.
        SaveProgressionYAML.writeSnapshot(restored,
                snapshot(3, 0, List.of(new ProgressionSnapshot.QuestRow(
                        2, "easy", 0, 10, 125.0, false, -1))));
        assertFalse(restored.contains("test-uuid.quests.2"));
        assertEquals(3, restored.getInt("test-uuid.recentRerolls"));
        assertEquals(7L, restored.getLong("other-uuid.timestamp"));
    }
}
