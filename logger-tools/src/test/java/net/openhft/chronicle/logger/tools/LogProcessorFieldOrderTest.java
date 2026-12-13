/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.logger.ChronicleLogLevel;
import net.openhft.chronicle.logger.DefaultChronicleLogWriter;
import net.openhft.chronicle.queue.ChronicleQueue;
import net.openhft.chronicle.wire.WireType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LogProcessorFieldOrderTest {
    @org.junit.jupiter.api.AfterEach
    void drainQueueReleasesBeforeTempDirectoryCleanup() {
        net.openhft.chronicle.core.io.BackgroundResourceReleaser.releasePendingResources();
    }

    @TempDir
    Path directory;

    @Test
    void processorReceivesLoggerNameAndThreadNameInDeclaredOrder() {
        String path = writeOneEntry("main", "com.acme.Svc", "hello");

        List<String> seen = new ArrayList<>();
        try (ChronicleLogReader reader = new ChronicleLogReader(path, WireType.BINARY_LIGHT)) {
            reader.processLogs(
                    (ts, level, loggerName, threadName, message, th, args) ->
                            seen.add("logger=" + loggerName + " thread=" + threadName + " message=" + message),
                    false);
        }

        assertEquals(1, seen.size());
        assertEquals("logger=com.acme.Svc thread=main message=hello", seen.get(0));
    }

    @Test
    void printfPrintsThreadNameBeforeLoggerName() throws Exception {
        String path = writeOneEntry("main", "com.acme.Svc", "hello");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream original = System.out;
        try {
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8.name()));
            try (ChronicleLogReader reader = new ChronicleLogReader(path, WireType.BINARY_LIGHT)) {
                reader.processLogs(ChronicleLogReader::printf, false);
            }
        } finally {
            System.setOut(original);
        }

        String printed = new String(out.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(printed.contains(" [INFO] [main] [com.acme.Svc] hello"), printed);
    }

    private String writeOneEntry(String threadName, String loggerName, String message) {
        String path = directory.resolve("log").toString();
        try (ChronicleQueue cq = ChronicleQueue.singleBuilder(path).wireType(WireType.BINARY_LIGHT).build()) {
            new DefaultChronicleLogWriter(cq).write(ChronicleLogLevel.INFO, 0L, threadName, loggerName, message);
        }
        return path;
    }
}
