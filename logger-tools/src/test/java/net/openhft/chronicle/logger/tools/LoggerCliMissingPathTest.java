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
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that {@link ChroniCat} and {@link ChroniTail} reject missing CLI paths
 * with a diagnostic on stderr and exit status 1 without creating empty directories.
 */
class LoggerCliMissingPathTest {

    @org.junit.jupiter.api.AfterEach
    void drainQueueReleasesBeforeTempDirectoryCleanup() {
        net.openhft.chronicle.core.io.BackgroundResourceReleaser.releasePendingResources();
    }

    @TempDir
    Path tempDir;

    @Test
    void chroniCatRejectsMissingPathWithExitOneAndDoesNotCreateDirectory() throws Exception {
        Path missing = tempDir.resolve("missing-cat-queue");
        assertFalse(Files.exists(missing));

        CliResult result = runCli(ChroniCat.class, ChroniCat::main, new String[]{missing.toString()});

        assertTrue(result.returned, "ChroniCat should return cleanly via exit seam");
        assertFalse(Files.exists(missing), "ChroniCat must not create a missing queue directory");
        assertTrue(result.err.contains(missing.toString()), "stderr should name missing path, was: " + result.err);
        assertEquals(1, result.exitCode);
    }

    @Test
    void chroniCatWithWireTypeRejectsMissingPathWithExitOne() throws Exception {
        Path missing = tempDir.resolve("missing-cat-typed-queue");
        assertFalse(Files.exists(missing));

        CliResult result = runCli(ChroniCat.class, ChroniCat::main, new String[]{"-w", "BINARY_LIGHT", missing.toString()});

        assertTrue(result.returned);
        assertFalse(Files.exists(missing), "ChroniCat must not create a missing queue directory");
        assertTrue(result.err.contains(missing.toString()), "stderr should name missing path, was: " + result.err);
        assertEquals(1, result.exitCode);
    }

    @Test
    void chroniTailRejectsMissingPathWithExitOneAndDoesNotCreateDirectory() throws Exception {
        Path missing = tempDir.resolve("missing-tail-queue");
        assertFalse(Files.exists(missing));

        CliResult result = runCli(ChroniTail.class, ChroniTail::main, new String[]{"-w", "BINARY_LIGHT", missing.toString()});

        assertTrue(result.returned, "ChroniTail should reject missing path immediately instead of tailing");
        assertFalse(Files.exists(missing), "ChroniTail must not create a missing queue directory");
        assertTrue(result.err.contains(missing.toString()), "stderr should name missing path, was: " + result.err);
        assertEquals(1, result.exitCode);
    }

    @Test
    void chroniCatReadsExistingQueueAndCycleFileWithExitZero() throws Exception {
        Path queueDir = tempDir.resolve("existing-queue");
        writeRecord(queueDir, "existing entry");
        try {
            CliResult dirResult = runCli(ChroniCat.class, ChroniCat::main, new String[]{queueDir.toString()});
            assertTrue(dirResult.returned);
            assertEquals(0, dirResult.exitCode);
            assertTrue(dirResult.out.contains("existing entry"), "stdout was: " + dirResult.out);

            Path cycleFile;
            try (Stream<Path> files = Files.list(queueDir)) {
                cycleFile = files.filter(p -> p.toString().endsWith(".cq4")).findFirst().orElseThrow(AssertionError::new);
            }
            CliResult fileResult = runCli(ChroniCat.class, ChroniCat::main, new String[]{cycleFile.toString()});
            assertTrue(fileResult.returned);
            assertEquals(0, fileResult.exitCode);
            assertTrue(fileResult.out.contains("existing entry"), "stdout was: " + fileResult.out);
        } finally {
            IOTools.deleteDirWithFiles(queueDir.toString());
        }
    }

    private static void writeRecord(Path queuePath, String message) throws IOException {
        try (ChronicleQueue queue = ChronicleQueue.singleBuilder(queuePath).wireType(WireType.BINARY_LIGHT).build()) {
            ChronicleLogWriter writer = new DefaultChronicleLogWriter(queue);
            writer.write(ChronicleLogLevel.INFO, System.currentTimeMillis(), "cli-thread", "cli", message);
            writer.close();
        }
    }

    private static CliResult runCli(Class<?> toolClass, Consumer<String[]> main, String[] args) throws Exception {
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        AtomicInteger exitStatus = new AtomicInteger(0);
        Field exitHandlerField = findExitHandlerField(toolClass);
        Object previousHandler = null;
        if (exitHandlerField != null) {
            previousHandler = exitHandlerField.get(null);
            exitHandlerField.set(null, (IntConsumer) exitStatus::set);
        }
        boolean returned;
        System.setOut(new PrintStream(out, true, "UTF-8"));
        System.setErr(new PrintStream(err, true, "UTF-8"));
        try {
            Thread t = new Thread(() -> main.accept(args), "cli-missing-path-test");
            t.setDaemon(true);
            t.start();
            t.join(1_500);
            returned = !t.isAlive();
            if (!returned) {
                t.interrupt();
                t.join(2_000);
            }
        } finally {
            if (exitHandlerField != null)
                exitHandlerField.set(null, previousHandler);
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        return new CliResult(returned, out.toString("UTF-8"), err.toString("UTF-8"), exitStatus.get());
    }

    private static Field findExitHandlerField(Class<?> toolClass) {
        try {
            Field f = toolClass.getDeclaredField("exitHandler");
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    private static final class CliResult {
        final boolean returned;
        final String out;
        final String err;
        final int exitCode;

        CliResult(boolean returned, String out, String err, int exitCode) {
            this.returned = returned;
            this.out = out;
            this.err = err;
            this.exitCode = exitCode;
        }
    }
}
