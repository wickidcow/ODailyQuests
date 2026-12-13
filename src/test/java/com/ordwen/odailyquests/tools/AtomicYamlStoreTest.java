package com.ordwen.odailyquests.tools;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AtomicYamlStoreTest {
    @TempDir Path directory;

    @Test
    void replacesPreviousSnapshotWithoutLeavingTemporaryFiles() throws IOException {
        File target = directory.resolve("streaks.yml").toFile();
        YamlConfiguration first = new YamlConfiguration();
        first.set("players.test.streak", 3);
        AtomicYamlStore.save(first, target);

        YamlConfiguration next = new YamlConfiguration();
        next.set("players.test.streak", 4);
        AtomicYamlStore.save(next, target);

        assertEquals(4, YamlConfiguration.loadConfiguration(target).getInt("players.test.streak"));
        try (var files = Files.list(directory)) {
            assertEquals(1L, files.count());
        }
    }
}
