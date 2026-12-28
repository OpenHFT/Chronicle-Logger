/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChronicleLogConfigPlaceholderTest {
    @Test
    void fileValueWinsAndAMissingKeyFallsBackToTheJvm(@TempDir Path directory) throws Exception {
        Properties fileValues = new Properties();
        fileValues.setProperty("java.version", "from-file");
        fileValues.setProperty("chronicle.logger.root.path", "${java.version}/${java.specification.version}");
        Path file = directory.resolve("logger.properties");
        try (OutputStream out = Files.newOutputStream(file)) {
            fileValues.store(out, null);
        }

        ChronicleLogConfig config = ChronicleLogConfig.load(file.toString());
        assertEquals("from-file/" + System.getProperty("java.specification.version"), config.getString("path"));
    }

    @Test
    void filePidPlaceholderUsesTheProcessId(@TempDir Path directory) throws Exception {
        Properties fileValues = new Properties();
        fileValues.setProperty("pid", "from-file");
        fileValues.setProperty("chronicle.logger.root.path", "${pid}");
        Path file = directory.resolve("logger.properties");
        try (OutputStream out = Files.newOutputStream(file)) {
            fileValues.store(out, null);
        }

        String processId = ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
        assertEquals(processId, ChronicleLogConfig.load(file.toString()).getString("path"));
    }

    @Test
    void directlySuppliedPropertiesKeepTheirLiteralValue() {
        Properties supplied = new Properties();
        supplied.setProperty("chronicle.logger.root.path", "${java.version}");
        assertEquals("${java.version}", ChronicleLogConfig.load(supplied).getString("path"));
    }
}
