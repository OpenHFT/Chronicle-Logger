/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.io.IOTools;
import net.openhft.chronicle.core.util.Time;
import net.openhft.chronicle.queue.ChronicleQueue;
import net.openhft.chronicle.queue.RollCycle;
import net.openhft.chronicle.queue.RollCycles;
import net.openhft.chronicle.queue.rollcycles.LargeRollCycles;
import net.openhft.chronicle.queue.rollcycles.LegacyRollCycles;
import net.openhft.chronicle.queue.rollcycles.SparseRollCycles;
import net.openhft.chronicle.queue.impl.single.SingleChronicleQueue;
import net.openhft.chronicle.wire.WireType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Locale;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for {@link LogAppenderConfig#build(String, String)}.
 */
class LogAppenderConfigTest {

    private static final Locale TURKISH = Locale.forLanguageTag("tr-TR");

    String basePath;

    @BeforeEach
    void setUp() throws Exception {
        Path path = Paths.get(OS.getTarget(), "log-appender-config-" + Time.uniqueId());
        Files.createDirectories(path);
        this.basePath = path.toString();
    }

    @AfterEach
    void cleanup() {
        IOTools.deleteDirWithFiles(this.basePath);
    }

    @Test
    void unsetBlockSizeKeepsBuilderDefault() {
        LogAppenderConfig config = new LogAppenderConfig();
        config.setProperties(new Properties(), "chronicle.logger.root.cfg.");
        long expected = ChronicleQueue.singleBuilder(basePath + "/expected").blockSize();

        try (ChronicleQueue queue = config.build(basePath + "/unset", null)) {
            assertEquals(expected, ((SingleChronicleQueue) queue).blockSize());
        }
    }

    @Test
    void explicitBlockSizeIsStillApplied() {
        LogAppenderConfig config = new LogAppenderConfig();
        config.setBlockSize(1 << 20);
        long expected = ChronicleQueue.singleBuilder(basePath + "/expected").blockSize(1 << 20).blockSize();

        try (ChronicleQueue queue = config.build(basePath + "/explicit", null)) {
            assertEquals(expected, ((SingleChronicleQueue) queue).blockSize());
        }
    }

    @Test
    void blockSizeFromPaddedFileValueReachesTheQueue() throws Exception {
        Path file = Paths.get(basePath, "logger.properties");
        Files.write(file, Collections.singletonList("chronicle.logger.root.cfg.blockSize=1048576 \t"),
                StandardCharsets.ISO_8859_1);
        LogAppenderConfig config = ChronicleLogConfig.load(file.toString()).getAppenderConfig();
        assertEquals(1 << 20, config.getBlockSize());
        long expected = ChronicleQueue.singleBuilder(basePath + "/expected").blockSize(1 << 20).blockSize();
        try (ChronicleQueue queue = config.build(basePath + "/padded", null)) {
            assertEquals(expected, ((SingleChronicleQueue) queue).blockSize());
        }
    }

    @Test
    void bufferCapacityAcceptsPaddedLongs() {
        LogAppenderConfig config = new LogAppenderConfig();
        config.setProperty("bufferCapacity", "\t 3000000000 ");
        assertEquals(3_000_000_000L, config.getBufferCapacity());
    }

    @Test
    void malformedNumericSettingsPreserveThePriorValues() {
        LogAppenderConfig config = new LogAppenderConfig();
        config.setBlockSize(1024);
        config.setBufferCapacity(8192);
        config.setProperty("blockSize", "1m");
        config.setProperty("bufferCapacity", "  ");
        config.setProperty("blockSize", "2147483648");
        assertEquals(1024, config.getBlockSize());
        assertEquals(8192, config.getBufferCapacity());
    }

    @Test
    void registeredDailyCyclesRetainTheirQueueLayouts() {
        for (RollCycle cycle : new RollCycle[]{LegacyRollCycles.DAILY, LargeRollCycles.LARGE_DAILY, SparseRollCycles.SMALL_DAILY}) {
            String name = ((Enum<?>) cycle).name();
            LogAppenderConfig config = new LogAppenderConfig();
            config.setRollCycle(" " + name.toLowerCase(Locale.ROOT) + " ");
            try (ChronicleQueue queue = config.build(basePath + "/" + name, null)) {
                assertSame(cycle, queue.rollCycle(), name);
            }
        }
    }

    @Test
    void unknownRollCycleStillFails() {
        LogAppenderConfig config = new LogAppenderConfig();
        config.setRollCycle("unknown_daily");
        assertThrows(IllegalArgumentException.class, () -> config.build(basePath + "/unknown", null));
    }

    @Test
    void rollCycleIsCaseInsensitive() {
        LogAppenderConfig config = new LogAppenderConfig();
        config.setRollCycle("fast_hourly");

        try (ChronicleQueue queue = config.build(basePath + "/roll", null)) {
            assertEquals(RollCycles.FAST_HOURLY, queue.rollCycle());
        }
    }

    @Test
    void wireTypeAndRollCycleParseUnderTurkishLocale() {
        Locale original = Locale.getDefault();
        Locale.setDefault(TURKISH);
        try {
            LogAppenderConfig config = new LogAppenderConfig();
            config.setRollCycle("fast_daily");

            try (ChronicleQueue queue = config.build(basePath + "/tr", "binary_light")) {
                assertEquals(WireType.BINARY_LIGHT, queue.wireType());
                assertEquals(RollCycles.FAST_DAILY, queue.rollCycle());
            }
        } finally {
            Locale.setDefault(original);
        }
    }
}
