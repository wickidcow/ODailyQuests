package com.ordwen.odailyquests.probe;

import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;

/**
 * CI ONLY: makes an externally downloaded Connector/J JAR visible to the
 * original, UNMODIFIED published 3.0.15 plugin via the system classloader.
 *
 * Never used for the 3.0.16 upgrade phase: the candidate must load the driver
 * from its own declared Paper library. Never bundled in the production JAR.
 */
public final class LegacyMySQLDriverAgent {
    private LegacyMySQLDriverAgent() { }

    public static void premain(String mysqlJarPath, Instrumentation instrumentation) throws Exception {
        if (!Boolean.getBoolean("odq.upgrade.probe")) {
            throw new IllegalStateException("Legacy JDBC agent is restricted to disposable CI");
        }
        if (mysqlJarPath == null || mysqlJarPath.isBlank()) {
            throw new IllegalArgumentException("Missing CI-only Connector/J path");
        }
        final Path driverPath = Path.of(mysqlJarPath).toAbsolutePath().normalize();
        if (!Files.isRegularFile(driverPath)
                || !driverPath.getFileName().toString().equals("mysql-connector-j-26.10.0.jar")) {
            throw new IllegalArgumentException("CI legacy driver is missing or not the vetted version");
        }
        // Attach the third-party driver to an ancestor classloader: HikariCP in
        // the plugin's Paper library loader must see the same JDBC driver.
        instrumentation.appendToSystemClassLoaderSearch(new JarFile(driverPath.toFile()));
        Class.forName("com.mysql.cj.jdbc.Driver", true, ClassLoader.getSystemClassLoader());
        System.out.println("ODQ_LEGACY_MYSQL_AGENT_READY connector=26.10.0"
                + " oldPublishedJarUnmodified=true");
    }
}
