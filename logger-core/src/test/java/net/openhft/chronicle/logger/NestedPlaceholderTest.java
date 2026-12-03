/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class NestedPlaceholderTest {
    @TempDir
    Path directory;

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void repeatedExternalPathsResolveInFileOrder() throws Exception {
        String a = System.setProperty("t.a", "${t.b}/a");
        String b = System.setProperty("t.b", "${t.c}/b");
        String c = System.setProperty("t.c", "c");
        try {
            Properties file = new Properties();
            file.setProperty("chronicle.logger.root.path", "${t.b}/${t.a}//");
            assertEquals("c/b/c/b/a//", load(file).getString("path"));
        } finally {
            restore("t.a", a);
            restore("t.b", b);
            restore("t.c", c);
        }
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void filePlaceholdersUseInheritedJvmDefaultsAndPreferLocalValues() throws Exception {
        Properties original = System.getProperties();
        Properties defaults = new Properties();
        defaults.setProperty("test.logger.install", "installation");
        defaults.setProperty("test.logger.directory", "system-default");
        Properties runtime = new Properties(defaults);
        runtime.putAll(original);
        runtime.remove("test.logger.install");
        runtime.remove("test.logger.directory");
        try {
            System.setProperties(runtime);
            assertEquals("installation", System.getProperty("test.logger.install"));
            Properties file = new Properties();
            file.setProperty("test.logger.directory", "local");
            file.setProperty("chronicle.logger.root.path",
                    "${test.logger.install}/${test.logger.directory}/orders");
            assertEquals("installation/local/orders", load(file).getString("path"));
        } finally {
            System.setProperties(original);
        }
    }

    @Test
    void localBranchesCanShareAValueAndRetainUnknownTokens() throws Exception {
        Properties file = new Properties();
        file.setProperty("java.version", "local");
        file.setProperty("first", "${java.version}/first");
        file.setProperty("second", "${java.version}/second");
        file.setProperty("chronicle.logger.root.path", "${first}:${second}:${logger.absent}:${unfinished");
        assertEquals("local/first:local/second:${logger.absent}:${unfinished", load(file).getString("path"));
    }

    @Test
    void substitutionCanCompleteAPlaceholder() throws Exception {
        Properties file = new Properties();
        file.setProperty("dollar", "$");
        file.setProperty("base", "logs");
        file.setProperty("chronicle.logger.root.path", "${dollar}{base}/app");
        assertEquals("logs/app", load(file).getString("path"));
    }

    @Test
    void emptyValuesAndAdjacentReferencesKeepTheirPositions() throws Exception {
        Properties file = new Properties();
        file.setProperty("prefix", "logs");
        file.setProperty("empty", "");
        file.setProperty("chronicle.logger.root.path", "${empty}${prefix}${empty}/${prefix}");
        assertEquals("logs/logs", load(file).getString("path"));
    }

    private ChronicleLogConfig load(Properties values) throws Exception {
        Path file = directory.resolve("logger.properties");
        try (OutputStream output = Files.newOutputStream(file)) {
            values.store(output, null);
        }
        ChronicleLogConfig config = ChronicleLogConfig.load(file.toString());
        assertNotNull(config, "configuration was rejected");
        return config;
    }

    private static void restore(String key, String value) {
        if (value == null)
            System.clearProperty(key);
        else
            System.setProperty(key, value);
    }
}
