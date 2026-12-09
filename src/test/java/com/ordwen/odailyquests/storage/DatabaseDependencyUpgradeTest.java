package com.ordwen.odailyquests.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.sql.*;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseDependencyUpgradeTest {
    @TempDir Path temp;

    @Test void sqliteExistingDatabaseSurvivesDriverUpdate() throws Exception {
        verify("org.sqlite.JDBC", "odq.legacy.sqlite", "jdbc:sqlite:" + temp.resolve("quests.db"));
    }

    @Test void h2ExistingDatabaseSurvivesDriverUpdate() throws Exception {
        verify("org.h2.Driver", "odq.legacy.h2", "jdbc:h2:file:" + temp.resolve("quests"));
    }

    private void verify(String driverClass, String legacyProperty, String url) throws Exception {
        URL legacyJar = Path.of(System.getProperty(legacyProperty)).toUri().toURL();
        // Child-first only for the driver implementation; shared SQL/SLF4J APIs use the parent.
        String prefix = driverClass.substring(0, driverClass.lastIndexOf('.') + 1);
        try (URLClassLoader legacy = new URLClassLoader(new URL[]{legacyJar}, getClass().getClassLoader()) {
            @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!name.startsWith(prefix)) return super.loadClass(name, resolve);
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) loaded = findClass(name);
                if (resolve) resolveClass(loaded);
                return loaded;
            }
        }) {
            Driver oldDriver = (Driver) Class.forName(driverClass, true, legacy).getConstructor().newInstance();
            try (Connection old = oldDriver.connect(url, new Properties()); Statement sql = old.createStatement()) {
                sql.executeUpdate("CREATE TABLE quest_fixture (player_id VARCHAR(36) PRIMARY KEY, progress INT NOT NULL)");
                sql.executeUpdate("INSERT INTO quest_fixture VALUES ('test-player', 7)");
                if (driverClass.equals("org.h2.Driver")) sql.execute("SHUTDOWN");
            }
        }
        HikariConfig config = new HikariConfig();
        config.setDriverClassName(driverClass);
        config.setJdbcUrl(url);
        config.setMaximumPoolSize(1);
        try (HikariDataSource dataSource = new HikariDataSource(config)) {
            try (Connection connection = dataSource.getConnection(); Statement sql = connection.createStatement()) {
                try (ResultSet rows = sql.executeQuery("SELECT progress FROM quest_fixture WHERE player_id = 'test-player'")) {
                    assertTrue(rows.next());
                    assertEquals(7, rows.getInt(1));
                    assertFalse(rows.next());
                }
                assertEquals(1, sql.executeUpdate("UPDATE quest_fixture SET progress = 8 WHERE player_id = 'test-player'"));
            }
            try (Connection connection = dataSource.getConnection(); Statement sql = connection.createStatement();
                 ResultSet rows = sql.executeQuery("SELECT progress FROM quest_fixture")) {
                assertTrue(rows.next());
                assertEquals(8, rows.getInt(1));
            }
        }
    }
}
