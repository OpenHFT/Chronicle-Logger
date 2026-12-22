/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.core.io.IOTools;
import net.openhft.chronicle.logger.ChronicleLogLevel;
import net.openhft.chronicle.logger.ChronicleLogWriter;
import net.openhft.chronicle.logger.DefaultChronicleLogWriter;
import net.openhft.chronicle.queue.ChronicleQueue;
import net.openhft.chronicle.wire.WireType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CLI regression tests for {@link ChroniCat} and {@link ChroniTail}.
 */
class LoggerTailArgumentsTest {
    @Test
    void chroniCatPrintsUsageWhenExtraArgumentProvided() throws Exception {
        Path base = Files.createTempDirectory("chroni-cat-extra");
        try {
            Path log = base.resolve("myApp");
            writeRecord(log, "cat extra {} {}");
            Path extra = base.resolve("extra");
            CliResult result = runCli(args -> ChroniCat.main(args), new String[]{log.toString(), extra.toString()}, null);
            assertTrue(result.returned, "ChroniCat with an extra argument should return");
            assertTrue(result.err.contains("Usage: ChroniCat"), result.err);
            assertFalse(result.out.contains("cat extra lhs rhs"), result.out);
            assertFalse(Files.exists(extra), "extra argument must not be opened as a queue");
        } finally {
            IOTools.deleteDirWithFiles(base.toString());
        }
    }

    @Test
    void chroniTailTailsPathWithoutWireTypeOption() throws Exception {
        Path log = Files.createTempDirectory("chroni-tail");
        try {
            writeRecord(log, "tail event {} {}");
            CliResult result = runCli(args -> ChroniTail.main(args), new String[]{log.toString()}, "tail event lhs rhs");
            assertTrue(result.out.contains("tail event lhs rhs"), "expected formatted message in ChroniTail output, err=" + result.err);
            assertFalse(result.err.contains("ArrayIndexOutOfBoundsException"), result.err);
        } finally {
            IOTools.deleteDirWithFiles(log.toString());
        }
    }

    @Test
    void chroniTailPrintsUsageWhenExtraArgumentProvided() throws Exception {
        Path base = Files.createTempDirectory("chroni-tail-extra");
        try {
            Path log = base.resolve("myApp");
            writeRecord(log, "tail extra {} {}");
            Path extra = base.resolve("extra");
            CliResult result = runCli(args -> ChroniTail.main(args), new String[]{log.toString(), extra.toString()}, null);
            assertTrue(result.returned, "ChroniTail with an extra argument should return instead of tailing");
            assertTrue(result.err.contains("Usage: ChroniTail"), result.err);
            assertFalse(Files.exists(extra), "extra argument must not be opened as a queue");
        } finally {
            IOTools.deleteDirWithFiles(base.toString());
        }
    }

    @Test
    void chroniTailPrintsUsageWhenWireTypeMissing() throws Exception {
        CliResult result = runCli(args -> ChroniTail.main(args), new String[]{"-w"}, null);
        assertTrue(result.returned, "ChroniTail -w should return");
        assertTrue(result.err.contains("Usage: ChroniTail"), result.err);
        assertFalse(result.err.contains("ArrayIndexOutOfBoundsException"), result.err);
    }

    @Test
    void explicitWireTypeOpensARealQueueUnderTurkishLocale() throws Exception {
        Path log = Files.createTempDirectory("chroni-tail-locale");
        Locale original = Locale.getDefault();
        try {
            writeRecord(log, "selected type {} {}");
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            String[] args = {"-w", "binary_light", log.toString()};
            CliResult result = runCli(ChroniTail::main, args, "selected type lhs rhs");
            assertTrue(result.out.contains("selected type lhs rhs"), result.err);
        } finally {
            Locale.setDefault(original);
            IOTools.deleteDirWithFiles(log.toString());
        }
    }

    private static void writeRecord(Path queuePath, String message) throws IOException {
        try (ChronicleQueue queue = ChronicleQueue.singleBuilder(queuePath).wireType(WireType.BINARY_LIGHT).build()) {
            ChronicleLogWriter writer = new DefaultChronicleLogWriter(queue);
            writer.write(
                    ChronicleLogLevel.INFO,
                    System.currentTimeMillis(),
                    "cli-thread",
                    "cli",
                    message,
                    null,
                    "lhs",
                    "rhs");
            writer.close();
        }
    }

    /**
     * Runs a CLI main method on a separate thread with System.out and System.err captured.
     * If {@code awaitOut} is not null, waits until it appears on stdout; then interrupts the
     * thread (which stops a tailing reader) and waits briefly for it to finish.
     */
    private static CliResult runCli(Consumer<String[]> main, String[] args, String awaitOut) throws Exception {
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        boolean returned;
        System.setOut(new PrintStream(out, true, "UTF-8"));
        System.setErr(new PrintStream(err, true, "UTF-8"));
        try {
            Thread t = new Thread(() -> main.accept(args), "cli-test");
            t.setDaemon(true);
            t.start();
            if (awaitOut != null) {
                long deadline = System.currentTimeMillis() + 10_000;
                while (t.isAlive() && System.currentTimeMillis() < deadline
                        && !out.toString("UTF-8").contains(awaitOut)) {
                    Thread.sleep(20);
                }
            } else {
                t.join(5_000);
            }
            returned = !t.isAlive();
            t.interrupt();
            t.join(5_000);
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        return new CliResult(returned, out.toString("UTF-8"), err.toString("UTF-8"));
    }

    private static final class CliResult {
        final boolean returned;
        final String out;
        final String err;

        CliResult(boolean returned, String out, String err) {
            this.returned = returned;
            this.out = out;
            this.err = err;
        }
    }
}
