/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.wire.WireType;

import java.io.File;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Command line tool that prints the contents of a Chronicle log and then waits for new entries,
 * like {@code tail -f}.
 *
 * <p>Usage: {@code ChroniTail [-w <wireType>] <path>}.</p>
 */
public final class ChroniTail {

    static volatile IntConsumer exitHandler = System::exit;

    private ChroniTail() {
    }

    /**
     * Start the tool.
     * <p>
     * Missing, unreadable, or unopenable queue paths and runtime read errors are reported to
     * {@link System#err} and terminate with exit status {@code 1} via {@link #exit(int)}
     * without creating directories or mutating queue files.
     *
     * @param args optional {@code -w <wireType>} then the path to the log directory or cycle file
     */
    public static void main(String[] args) {
        boolean hasWireType = args.length > 0 && "-w".equals(args[0]);
        int pathIndex = hasWireType ? 2 : 0;
        if (args.length != pathIndex + 1) {
            System.err.println("\nUsage: ChroniTail [-w <wireType>] <path>");
            System.err.println("  <wireType> - wire format, default BINARY_LIGHT");
            System.err.println("  <path>     - base path of Chronicle Logs storage");
            return;
        }
        try {
            WireType wireType = hasWireType
                    ? WireType.valueOf(args[1].trim().toUpperCase(Locale.ROOT))
                    : WireType.BINARY_LIGHT;
            String path = args[pathIndex].trim();
            File logPath = new File(path);
            if (!logPath.exists() || !logPath.canRead()) {
                System.err.println("Chronicle log path does not exist or cannot be read: " + logPath);
                exit(1);
                return;
            }
            try (ChronicleLogReader reader = new ChronicleLogReader(path, wireType)) {
                reader.processLogs(ChronicleLogReader::printf, true);
            }
        } catch (Exception e) {
            e.printStackTrace(System.err);
            exit(1);
        }
    }

    /**
     * Package-overridable termination seam for CLI exit status handling.
     *
     * @param status process exit code
     */
    static void exit(int status) {
        exitHandler.accept(status);
    }
}
