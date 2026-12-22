/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.io.IOTools;
import net.openhft.chronicle.core.onoes.ExceptionHandler;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
        List<String> warnings = new ArrayList<>();
        withCapturedWarnings(warnings, () -> {
            LogAppenderConfig config = new LogAppenderConfig();
            config.setBlockSize(1024);
            config.setBufferCapacity(8192);
            config.setProperty("blockSize", "1m");
            config.setProperty("bufferCapacity", "  ");
            config.setProperty("blockSize", "2147483648");
            assertEquals(1024, config.getBlockSize());
            assertEquals(8192, config.getBufferCapacity());
        });
        assertEquals(3, warnings.size(), "Expected warnings for malformed numeric properties: " + warnings);
        assertTrue(warnings.get(0).contains("blockSize") && warnings.get(0).contains("1m"), warnings.get(0));
        assertTrue(warnings.get(1).contains("bufferCapacity"), warnings.get(1));
        assertTrue(warnings.get(2).contains("blockSize") && warnings.get(2).contains("2147483648"), warnings.get(2));
    }

    @Test
    void booleanPropertiesAcceptFullVocabulary() {
        List<String> warnings = new ArrayList<>();
        withCapturedWarnings(warnings, () -> {
            BooleanConfig config = new BooleanConfig();
            for (String truthy : new String[]{"true", "TRUE", " yes ", "Y", "on", "ON", "1", "t", "T"}) {
                config.setEnabled(false);
                config.setProperty("enabled", truthy);
                assertTrue(config.isEnabled(), "Expected truthy value: " + truthy);
            }
            for (String falsy : new String[]{"false", "FALSE", " no ", "N", "off", "OFF", "0", "f", "F"}) {
                config.setEnabled(true);
                config.setProperty("enabled", falsy);
                assertFalse(config.isEnabled(), "Expected falsy value: " + falsy);
            }
        });
        assertTrue(warnings.isEmpty(), "Unexpected warnings for valid booleans: " + warnings);
    }

    @Test
    void invalidBooleanPropertyWarnsAndKeepsDefault() {
        List<String> warnings = new ArrayList<>();
        withCapturedWarnings(warnings, () -> {
            BooleanConfig config = new BooleanConfig();
            config.setEnabled(true);
            config.setProperty("enabled", "maybe");
            assertTrue(config.isEnabled(), "Invalid boolean must keep prior true default");

            config.setEnabled(false);
            config.setProperty("enabled", "2");
            assertFalse(config.isEnabled(), "Invalid boolean must keep prior false default");

            config.setEnabled(true);
            config.setProperty("enabled", "   ");
            assertTrue(config.isEnabled(), "Blank boolean must keep prior true default");
        });
        assertEquals(3, warnings.size(), "Expected warnings for invalid boolean values: " + warnings);
        assertTrue(warnings.get(0).contains("enabled") && warnings.get(0).contains("maybe"), warnings.get(0));
        assertTrue(warnings.get(1).contains("enabled") && warnings.get(1).contains("2"), warnings.get(1));
        assertTrue(warnings.get(2).contains("enabled"), warnings.get(2));
    }

    private static void withCapturedWarnings(List<String> warnings, Runnable action) {
        ExceptionHandler capture = (clazz, message, thrown) -> warnings.add(String.valueOf(message));
        Jvm.setExceptionHandlers(Jvm.error(), capture, Jvm.debug());
        try {
            action.run();
        } finally {
            Jvm.resetExceptionHandlers();
        }
    }

    public static class BooleanConfig extends LogAppenderConfig {
        private boolean enabled;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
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
