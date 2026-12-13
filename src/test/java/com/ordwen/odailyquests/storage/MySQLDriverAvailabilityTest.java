package com.ordwen.odailyquests.storage;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Driver;

import static org.junit.jupiter.api.Assertions.*;

class MySQLDriverAvailabilityTest {
    @Test
    void mysqlJdbcDriverIsAvailableToPersistenceCode() throws Exception {
        Class<?> driver = Class.forName("com.mysql.cj.jdbc.Driver");
        assertTrue(Driver.class.isAssignableFrom(driver),
                "MySQL connection pool must have the actual JDBC driver");
    }

    @Test
    void packagedPluginDeclaresTheMysqlDriverLibrary() throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(stream, "Missing packaged plugin.yml");
            String yml = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(yml.contains("com.mysql:mysql-connector-j:26.10.0"),
                    "Paper must resolve the MySQL JDBC driver at plugin startup");
        }
    }
}
