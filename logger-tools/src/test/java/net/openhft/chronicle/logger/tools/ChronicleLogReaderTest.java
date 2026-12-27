/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.core.util.Time;
import net.openhft.chronicle.logger.ChronicleLogLevel;
import net.openhft.chronicle.logger.ChronicleLogWriter;
import net.openhft.chronicle.logger.DefaultChronicleLogWriter;
import net.openhft.chronicle.queue.ChronicleQueue;
import net.openhft.chronicle.wire.WireType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChronicleLogReaderTest {

    @TempDir
    Path tempDir;

    @Test
    void readTest() throws Exception {
        Path queueDir = Files.createDirectory(tempDir.resolve("binary-chronicle"));
        try (ChronicleQueue queue = ChronicleQueue.singleBuilder(queueDir.toFile())
                .wireType(WireType.BINARY_LIGHT)
                .build();
             ChronicleLogWriter writer = new DefaultChronicleLogWriter(queue)) {
            writer.write(ChronicleLogLevel.INFO, System.currentTimeMillis(), "main", "binary-chronicle", "test {} {} {}", null, 1, 100L, 100.123D);
            writer.write(ChronicleLogLevel.INFO, System.currentTimeMillis(), "main", "binary-chronicle", "test {} {} {}", null, 2, 100L, 100.123D);
            writer.write(ChronicleLogLevel.INFO, System.currentTimeMillis(), "main", "binary-chronicle", "test {} {} {}", null, 3, 100L, 100.123D);
        }

        AtomicInteger seen = new AtomicInteger();
        try (ChronicleLogReader reader = new ChronicleLogReader(queueDir.toString(), WireType.BINARY_LIGHT)) {
            reader.processLogs((ts, level, loggerName, threadName, message, throwable, args) -> seen.incrementAndGet(), false);
        }
        assertEquals(3, seen.get(), "Expected all 3 logged entries to be read from " + queueDir);

        // Missing-path rejection contract must remain intact
        String missing = tempDir.resolve("binary-chronicle-missing-" + Time.uniqueId()).toString();
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new ChronicleLogReader(missing, WireType.BINARY_LIGHT));
        assertTrue(ex.getMessage().contains(missing), ex.getMessage());
    }
}
