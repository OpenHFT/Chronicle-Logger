/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.wire.WireType;

import java.io.File;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Command line tool that tails a Chronicle log and prints
 * new entries as soon as they are written.
 * <p>
 * The tool creates a {@link ChronicleLogReader} in waiting mode so it
 * behaves like <code>tail -f</code> on a Chronicle Queue.
 */
public final class ChroniTail {

    static volatile IntConsumer exitHandler = System::exit;

    private ChroniTail() {
    }

    /**
     * Tail the log specified on the command line.
     * <p>
     * Missing or unreadable queue paths are reported to {@link System#err} and terminate
     * with exit status {@code 1} via {@link #exit(int)} without creating directories.
     *
     * @param args command line options
     *             <ul>
     *             <li><code>-w &lt;wireType&gt;</code> optional wire format,
     *             default is BINARY_LIGHT</li>
     *             <li><code>&lt;path&gt;</code> base path of Chronicle log storage</li>
     *             </ul>
     */
    public static void main(String[] args) {
        try {
            boolean hasWireType = args.length > 0 && "-w".equals(args[0]);
            int pathIndex = hasWireType ? 2 : 0;
            if (args.length == pathIndex + 1) {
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

            } else {
                System.err.println("\nUsage: ChroniTail [-w <wireType>] <path>");
                System.err.println("  <wireType> - wire format, default BINARY_LIGHT");
                System.err.println("  <path>     - base path of Chronicle Logs storage");
            }
        } catch (Exception e) {
            e.printStackTrace(System.err);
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
