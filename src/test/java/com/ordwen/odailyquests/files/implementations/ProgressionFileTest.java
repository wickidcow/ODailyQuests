package com.ordwen.odailyquests.files.implementations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProgressionFileTest {
    @TempDir Path directory;

    @Test
    void malformedProgressionCannotBecomeEmptyPlayerData() throws Exception {
        Path file = directory.resolve("progression.yml");
        String invalid = "players: [not-closed\n";
        Files.writeString(file, invalid);
        assertThrows(IllegalStateException.class,
                () -> ProgressionFile.readConfiguration(file.toFile()));
        assertEquals(invalid, Files.readString(file));
    }

    @Test
    void validProgressionStillLoads() throws Exception {
        Path file = directory.resolve("progression.yml");
        Files.writeString(file, "test-uuid:\n  timestamp: 456\n  recentRerolls: 2\n");
        var loaded = ProgressionFile.readConfiguration(file.toFile());
        assertEquals(456L, loaded.getLong("test-uuid.timestamp"));
        assertEquals(2, loaded.getInt("test-uuid.recentRerolls"));
    }
}
