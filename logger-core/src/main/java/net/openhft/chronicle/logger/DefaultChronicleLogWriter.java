/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import net.openhft.chronicle.core.io.ClosedIllegalStateException;
import net.openhft.chronicle.queue.ChronicleQueue;
import net.openhft.chronicle.queue.ExcerptAppender;
import net.openhft.chronicle.wire.DocumentContext;
import net.openhft.chronicle.wire.Wire;
import net.openhft.chronicle.wire.WireType;
import org.jetbrains.annotations.NotNull;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Locale;

/**
 * Writes log entries to a {@link ChronicleQueue}.
 * Each log event is serialised to the queue using the configured wire type.
 */
public class DefaultChronicleLogWriter implements ChronicleLogWriter {

    private static final ThreadLocal<Boolean> REENTRANCY_FLAG = ThreadLocal.withInitial(() -> false);
    // Locale.ROOT keeps the ISO calendar and ASCII digits whatever the default locale
    private static final ThreadLocal<SimpleDateFormat> tsFormatter = ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT));

    private final ChronicleQueue cq;

    /**
     * Creates a writer that appends log entries to the supplied queue.
     *
     * @param cq the target queue, not {@code null}
     */
    public DefaultChronicleLogWriter(@NotNull ChronicleQueue cq) {
        this.cq = cq;
    }

    @Override
    public void close() {
        cq.close();
    }

    /**
     * Records a log event without a throwable or arguments.
     *
     * @param level      the severity level
     * @param timestamp  epoch time in milliseconds
     * @param threadName name of the emitting thread
     * @param loggerName name of the logger
     * @param message    formatted message text
     */
    @Override
    public void write(
            final ChronicleLogLevel level,
            final long timestamp,
            final String threadName,
            final String loggerName,
            final String message) {
        write(level, timestamp, threadName, loggerName, message, null);
    }

    /**
     * Records a log event with optional throwable and arguments.
     *
     * @param level      the severity level
     * @param timestamp  epoch time in milliseconds
     * @param threadName name of the emitting thread
     * @param loggerName name of the logger
     * @param message    formatted message text
     * @param throwable  associated exception, may be {@code null}
     * @param args       application-specific values to serialise
     */
    @Override
    public void write(
            final ChronicleLogLevel level,
            final long timestamp,
            final String threadName,
            final String loggerName,
            final String message,
            final Throwable throwable,
            final Object... args) {
        if (REENTRANCY_FLAG.get() || cq.isClosed()) {
            printLogMessage(level, timestamp, threadName, loggerName, message, throwable, args);
            return;
        }
        REENTRANCY_FLAG.set(true);
        try {
            writeToQueue(level, timestamp, threadName, loggerName, message, throwable, args);
        } catch (ClosedIllegalStateException t) {
            printLogMessage(level, timestamp, threadName, loggerName, message, throwable, args);
        }
    }

    private static void printLogMessage(ChronicleLogLevel level, long timestamp, String threadName, String loggerName, String message, Throwable throwable, Object[] args) {
        if (throwable == null) {
            System.err.printf("%s [%s] %s %s - %s%s%n",
                    tsFormatter.get().format(timestamp),
                    threadName,
                    level.toString(),
                    loggerName,
                    message,
                    Arrays.toString(args));

        } else {
            System.err.printf("%s [%s] %s %s - %s%s - %s%n",
                    tsFormatter.get().format(timestamp),
                    threadName,
                    level.toString(),
                    loggerName,
                    message,
                    Arrays.toString(args),
                    throwable);
            throwable.printStackTrace(System.err);
        }
    }

    private void writeToQueue(ChronicleLogLevel level, long timestamp, String threadName, String loggerName, String message, Throwable throwable, Object[] args) {
        try (ExcerptAppender appender = cq.createAppender();
             final DocumentContext dc = appender.writingDocument()) {
            Wire wire = dc.wire();
            assert wire != null;
            wire
                    .write("ts").int64(timestamp)
                    .write("level").asEnum(level)
                    .write("threadName").text(threadName)
                    .write("loggerName").text(loggerName)
                    .write("message").text(message);

            if (throwable != null) {
                wire.write("throwable").throwable(throwable);
            }

            if (args != null && args.length > 0) {
                wire.write("args").sequence(vo -> {
                    for (Object o : args)
                        try {
                            vo.object(o);
                        } catch (IllegalArgumentException unsupported) {
                            vo.text(o.toString());
                        }
                });
            }
        } finally {
            REENTRANCY_FLAG.set(false);
        }
    }

    public WireType getWireType() {
        return cq.wireType();
    }
}
