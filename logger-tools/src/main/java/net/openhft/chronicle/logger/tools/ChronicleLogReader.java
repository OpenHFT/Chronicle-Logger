/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.logger.ChronicleLogLevel;
import net.openhft.chronicle.queue.ChronicleQueue;
import net.openhft.chronicle.queue.ExcerptTailer;
import net.openhft.chronicle.queue.impl.single.SingleChronicleQueue;
import net.openhft.chronicle.wire.DocumentContext;
import net.openhft.chronicle.wire.ValueIn;
import net.openhft.chronicle.wire.Wire;
import net.openhft.chronicle.wire.WireType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.helpers.MessageFormatter;

import java.io.Closeable;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Utility class that sequentially reads log entries from a Chronicle Queue.
 * Each entry is parsed and forwarded to a {@link ChronicleLogProcessor}.
 * The reader forms the basis of tools that tail or print Chronicle logs.
 */
public class ChronicleLogReader implements Closeable {
    // Locale.ROOT keeps the ISO calendar and ASCII digits whatever the default locale
    private static final SimpleDateFormat tsFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);
    private final ChronicleQueue cq;

    /**
     * Create a reader that expects the default wire type.
     *
     * @param path base directory of the Chronicle log storage
     */
    public ChronicleLogReader(
            @NotNull String path) {
        this(path, WireType.BINARY_LIGHT);
    }

    /**
     * Create a reader for a specific wire type.
     *
     * @param path     base directory or cycle file of the Chronicle log storage
     * @param wireType wire format to read, must match the writer configuration
     */
    public ChronicleLogReader(
            @NotNull String path,
            @NotNull WireType wireType) {
        File target = new File(path);
        validateInspectionTarget(target, OS.isWindows());
        SingleChronicleQueue queue;
        if (OS.isWindows()) {
            queue = ChronicleQueue.singleBuilder(target).wireType(wireType).build();
        } else {
            queue = ChronicleQueue.singleBuilder(target).wireType(wireType).readOnly(true).build();
        }
        cq = queue;
    }

    /**
     * Validates that {@code target} is an existing, readable Chronicle Queue directory or cycle file
     * before opening mappings, and refuses read-only targets on Windows where Chronicle Queue cannot
     * map files read-only.
     */
    static void validateInspectionTarget(@NotNull File target, boolean isWindows) {
        if (!target.exists() || !target.canRead()) {
            throw new IllegalArgumentException("Chronicle log path does not exist or cannot be read: " + target);
        }
        if (target.isFile()) {
            if (!target.getName().endsWith(SingleChronicleQueue.SUFFIX)) {
                throw new IllegalArgumentException("Chronicle log file is not a " + SingleChronicleQueue.SUFFIX + " cycle file: " + target);
            }
            File parent = target.getParentFile();
            if (parent != null) {
                validateQueueFilesReadableAndPlatformSupported(parent, isWindows);
            } else if (isWindows && !target.canWrite()) {
                throw new IllegalStateException("Read-only Chronicle Queue inspection is not supported on Windows: " + target);
            }
            return;
        }
        if (!target.isDirectory()) {
            throw new IllegalArgumentException("Chronicle log path is neither a directory nor a cycle file: " + target);
        }
        validateQueueFilesReadableAndPlatformSupported(target, isWindows);
    }

    private static void validateQueueFilesReadableAndPlatformSupported(@NotNull File dir, boolean isWindows) {
        File[] entries = dir.listFiles();
        if (entries == null) {
            throw new IllegalArgumentException("Chronicle log directory cannot be listed: " + dir);
        }
        boolean hasQueueMember = false;
        for (File entry : entries) {
            String name = entry.getName();
            if (name.endsWith(SingleChronicleQueue.SUFFIX) || name.endsWith(".cq4t")) {
                hasQueueMember = true;
                if (!entry.canRead()) {
                    throw new IllegalArgumentException("Chronicle queue member cannot be read: " + entry);
                }
                if (isWindows && !entry.canWrite()) {
                    throw new IllegalStateException("Read-only Chronicle Queue inspection is not supported on Windows: " + entry);
                }
            }
        }
        if (!hasQueueMember) {
            throw new IllegalArgumentException("Directory contains no Chronicle Queue files: " + dir);
        }
        if (isWindows && !dir.canWrite()) {
            throw new IllegalStateException("Read-only Chronicle Queue inspection is not supported on Windows: " + dir);
        }
    }

    /**
     * Simple {@link ChronicleLogProcessor} implementation. Prints formatted message to stdout
     */
    public static void printf(
            long timestamp,
            ChronicleLogLevel level,
            String loggerName,
            String threadName,
            String message,
            @Nullable Throwable throwable,
            Object[] args) {

        message = MessageFormatter.arrayFormat(message, args).getMessage();

        if (throwable == null) {
            System.out.printf("%s [%s] [%s] [%s] %s%n",
                    tsFormat.format(timestamp),
                    level.toString(),
                    threadName,
                    loggerName,
                    message);

        } else {
            System.out.printf("%s [%s] [%s] [%s] %s%n%s%n",
                    tsFormat.format(timestamp),
                    level.toString(),
                    threadName,
                    loggerName,
                    message,
                    throwable);
        }
    }

    /**
     * Read entries from the queue and pass them to the supplied processor.
     *
     * @param processor handler invoked for every decoded log entry
     * @param waitForIt if {@code true} wait for new data when the end is reached
     */
    public void processLogs(@NotNull ChronicleLogProcessor processor, boolean waitForIt) {
        ExcerptTailer tailer = cq.createTailer();
        for (; ; ) {
            try (DocumentContext dc = tailer.readingDocument()) {
                Wire wire = dc.wire();
                if (wire == null)
                    if (waitForIt) {
                        try {
                            Thread.sleep(50L);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                        continue;
                    } else {
                        break;
                    }

                long timestamp = wire.read("ts").int64();
                ChronicleLogLevel level = wire.read("level").asEnum(ChronicleLogLevel.class);
                String threadName = wire.read("threadName").text();
                String loggerName = wire.read("loggerName").text();
                String message = wire.read("message").text();
                Throwable th = null;
                List<Object> argsL = new ArrayList<>();
                while (wire.hasMore()) {
                    StringBuilder eventName = new StringBuilder();
                    ValueIn valueIn = wire.readEventName(eventName);
                    if ("throwable".contentEquals(eventName)) {
                        th = valueIn.throwable(false);
                    } else if ("args".contentEquals(eventName)) {
                        valueIn.sequence(argsL, (l, vi) -> {
                            while (vi.hasNextSequenceItem()) {
                                l.add(vi.object(Object.class));
                            }
                        });
                    } else {
                        valueIn.skipValue();
                    }
                }
                Object[] args = argsL.toArray(new Object[0]);
                processor.process(timestamp, level, loggerName, threadName, message, th, args);
            }
        }
    }

    @Override
    public void close() {
        cq.close();
    }
}
