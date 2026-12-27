/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.core.Jvm;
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

    @Test
    void subprocessChroniCatAndChroniTailFailWithExitOneOnUnreadableMetadataAndSucceedOnReadOnlyQueueAndCycleFile() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(net.openhft.chronicle.core.OS.isWindows(),
                "POSIX chmod read-only snapshot test runs on non-Windows");

        // 1. Negative control: readable queue directory with unreadable metadata.cq4t MUST exit 1 in real subprocesses
        Path brokenDir = tempDir.resolve("unreadable-meta-queue");
        writeRecord(brokenDir, "unreachable-entry");
        Path metaFile;
        try (Stream<Path> s = Files.list(brokenDir)) {
            metaFile = s.filter(p -> p.toString().endsWith(".cq4t")).findFirst().orElseThrow(AssertionError::new);
        }
        java.util.Map<String, String> brokenBefore = sha256ByFile(brokenDir);
        assertTrue(metaFile.toFile().setReadable(false, false), "setReadable(false) must succeed");
        try {
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isReadable(metaFile),
                    "Non-root user required to enforce chmod 0000 unreadability");
            SubprocessResult catFail = runSubprocess(ChroniCat.class, brokenDir.toString());
            assertEquals(1, catFail.exitCode, "ChroniCat must exit 1 on unreadable metadata, stderr=" + catFail.err);
            assertTrue(catFail.err.contains("cannot be read") || catFail.err.contains("Exception"), catFail.err);

            SubprocessResult tailFail = runSubprocess(ChroniTail.class, brokenDir.toString());
            assertEquals(1, tailFail.exitCode, "ChroniTail must exit 1 on unreadable metadata, stderr=" + tailFail.err);
            assertTrue(tailFail.err.contains("cannot be read") || tailFail.err.contains("Exception"), tailFail.err);
        } finally {
            assertTrue(metaFile.toFile().setReadable(true, false), "restore readable on metadata");
        }
        assertEquals(brokenBefore, sha256ByFile(brokenDir), "Failed open must not mutate queue files");

        // 2. Positive control: read-only queue directory snapshot + valid .cq4 cycle file in real subprocesses, plus clean tail worker stop
        Path roDir = tempDir.resolve("ro-snapshot-queue");
        writeRecord(roDir, "ro-snapshot-entry");
        Path cycleFile;
        try (Stream<Path> s = Files.list(roDir)) {
            cycleFile = s.filter(p -> p.toString().endsWith(".cq4")).findFirst().orElseThrow(AssertionError::new);
        }
        java.util.Map<String, String> roBefore = sha256ByFile(roDir);
        for (java.io.File f : java.util.Objects.requireNonNull(roDir.toFile().listFiles())) {
            assertTrue(f.setWritable(false, false), "setWritable(false) failed for " + f);
            assertFalse(Files.isWritable(f.toPath()), "expected read-only file " + f);
        }
        assertTrue(roDir.toFile().setWritable(false, false), "setWritable(false) failed for " + roDir);
        try {
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isWritable(roDir),
                    "Non-root user required to enforce read-only directory");
            SubprocessResult catDirOk = runSubprocess(ChroniCat.class, roDir.toString());
            assertEquals(0, catDirOk.exitCode, "ChroniCat must exit 0 on read-only queue dir, stderr=" + catDirOk.err);
            assertTrue(catDirOk.out.contains("ro-snapshot-entry"), catDirOk.out);

            SubprocessResult catFileOk = runSubprocess(ChroniCat.class, cycleFile.toString());
            assertEquals(0, catFileOk.exitCode, "ChroniCat must exit 0 on read-only .cq4 cycle file, stderr=" + catFileOk.err);
            assertTrue(catFileOk.out.contains("ro-snapshot-entry"), catFileOk.out);

            // Verify ChroniTail reads from read-only queue, exits with code 0 on interrupt, and leaves NO surviving worker thread
            PrintStream origOut = System.out;
            PrintStream origErr = System.err;
            ByteArrayOutputStream tailOut = new ByteArrayOutputStream();
            ByteArrayOutputStream tailErr = new ByteArrayOutputStream();
            AtomicInteger tailExit = new AtomicInteger(0);
            IntConsumer prevHandler = ChroniTail.exitHandler;
            ChroniTail.exitHandler = tailExit::set;
            System.setOut(new PrintStream(tailOut, true, "UTF-8"));
            System.setErr(new PrintStream(tailErr, true, "UTF-8"));
            Thread worker;
            try {
                worker = new Thread(() -> ChroniTail.main(new String[]{roDir.toString()}), "ro-chronitail-worker");
                worker.setDaemon(true);
                worker.start();
                long deadline = System.currentTimeMillis() + 5_000L;
                while (worker.isAlive() && System.currentTimeMillis() < deadline
                        && !tailOut.toString("UTF-8").contains("ro-snapshot-entry")) {
                    Thread.sleep(20L);
                }
                worker.interrupt();
                worker.join(5_000L);
            } finally {
                ChroniTail.exitHandler = prevHandler;
                System.setOut(origOut);
                System.setErr(origErr);
            }
            assertFalse(worker.isAlive(), "ChroniTail worker thread must terminate after interrupt");
            assertEquals(0, tailExit.get(), "Interrupted ChroniTail must not report error exit: " + tailErr.toString("UTF-8"));
            assertTrue(tailOut.toString("UTF-8").contains("ro-snapshot-entry"), tailOut.toString("UTF-8"));
        } finally {
            assertTrue(roDir.toFile().setWritable(true, true), "restore writable on roDir");
            for (java.io.File f : java.util.Objects.requireNonNull(roDir.toFile().listFiles())) {
                assertTrue(f.setWritable(true, true), "restore writable on " + f);
            }
        }
        assertEquals(roBefore, sha256ByFile(roDir), "Read-only inspection must not mutate any queue bytes");
    }

    @Test
    void startupWithMissingFileCycleAndTypedLiteralAcrossTwoLocalesReopensReadOnly() throws Exception {
        java.util.Locale savedLocale = java.util.Locale.getDefault();
        java.util.TimeZone savedTimeZone = java.util.TimeZone.getDefault();
        String[] tags = new String[]{"tr-TR", "th-TH-u-nu-thai"};
        for (int i = 0; i < tags.length; i++) {
            String tag = tags[i];
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag(tag));
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
            try {
                // 1. Missing configuration file returns null cleanly.
                Path missingCfg = tempDir.resolve("missing-" + i + ".properties");
                assertNull(net.openhft.chronicle.logger.ChronicleLogConfig.load(missingCfg.toString()));

                // 2. Cyclic placeholder definition terminates with a diagnostic and returns null.
                Path cycleCfg = tempDir.resolve("cycle-" + i + ".properties");
                Files.write(cycleCfg, java.util.Arrays.asList(
                        "a=${b}",
                        "b=${a}",
                        "chronicle.logger.root.path=${a}"
                ), java.nio.charset.StandardCharsets.ISO_8859_1);
                PrintStream origErr = System.err;
                ByteArrayOutputStream cycleErr = new ByteArrayOutputStream();
                net.openhft.chronicle.logger.ChronicleLogConfig cyclicLoaded;
                try {
                    System.setErr(new PrintStream(cycleErr, true, "UTF-8"));
                    cyclicLoaded = net.openhft.chronicle.logger.ChronicleLogConfig.load(cycleCfg.toString());
                } finally {
                    System.setErr(origErr);
                }
                assertNull(cyclicLoaded, "Cyclic config must be rejected under locale " + tag);
                String diag = cycleErr.toString("UTF-8");
                assertTrue(diag.contains("Circular placeholder reference"), "Expected cycle diagnostic under " + tag + ", got: " + diag);

                // 3. Properties object preserves literal placeholders, trims level, keeps Queue default blockSize,
                //    and reopens read-only via ChroniCat with ISO timestamps and unchanged SHA-256 digests.
                java.util.Properties props = new java.util.Properties();
                props.setProperty("chronicle.logger.root.level", " info ");
                props.setProperty("chronicle.logger.root.cfg.rollCycle", "fast_daily");
                net.openhft.chronicle.logger.ChronicleLogConfig cfg = net.openhft.chronicle.logger.ChronicleLogConfig.load(props);
                assertNotNull(cfg);
                assertEquals(ChronicleLogLevel.INFO, cfg.getLevel("com.acme.OrderLog"));

                Path expectedQueueDir = tempDir.resolve("expected-default-" + i);
                long expectedBlockSize = ChronicleQueue.singleBuilder(expectedQueueDir).blockSize();
                Path queueDir = tempDir.resolve("locale-ro-" + i);
                try (ChronicleQueue queue = cfg.getAppenderConfig().build(queueDir.toString(), "binary_light")) {
                    assertEquals(expectedBlockSize, ((net.openhft.chronicle.queue.impl.single.SingleChronicleQueue) queue).blockSize());
                    ChronicleLogWriter writer = new DefaultChronicleLogWriter(queue);
                    writer.write(ChronicleLogLevel.INFO, 1718454645123L, "worker-1", "com.acme.OrderLog", "${literal.unexpanded}");
                    writer.close();
                }

                java.util.Map<String, String> before = sha256ByFile(queueDir);
                boolean madeReadOnly = queueDir.toFile().setWritable(false, false);
                try {
                    java.util.List<String> jvmProps = new java.util.ArrayList<>();
                    jvmProps.add("-Duser.timezone=UTC");
                    if ("tr-TR".equals(tag)) {
                        jvmProps.add("-Duser.language=tr");
                        jvmProps.add("-Duser.country=TR");
                    } else {
                        jvmProps.add("-Duser.language=th");
                        jvmProps.add("-Duser.country=TH");
                    }
                    SubprocessResult catResult = runSubprocessWithProps(ChroniCat.class, jvmProps, queueDir.toString());
                    assertEquals(0, catResult.exitCode, "ChroniCat stderr=" + catResult.err);
                    assertTrue(catResult.out.contains("2024-06-15 12:30:45.123 [INFO] [worker-1] [com.acme.OrderLog] ${literal.unexpanded}"),
                            "Unexpected ChroniCat output under " + tag + ": " + catResult.out);
                } finally {
                    if (madeReadOnly) {
                        assertTrue(queueDir.toFile().setWritable(true, true));
                    }
                }
                assertEquals(before, sha256ByFile(queueDir), "Reopen under " + tag + " must not mutate queue files");
                IOTools.deleteDirWithFiles(queueDir.toString());
            } finally {
                java.util.Locale.setDefault(savedLocale);
                java.util.TimeZone.setDefault(savedTimeZone);
            }
        }
    }

    @Test
    void windowsReadOnlyPolicyRefusesReadOnlyTargetsAndNonQueueDirectories() throws Exception {
        Path emptyDir = Files.createDirectories(tempDir.resolve("empty-non-queue"));
        assertThrows(IllegalArgumentException.class,
                () -> ChronicleLogReader.validateInspectionTarget(emptyDir.toFile(), false));
        assertThrows(IllegalArgumentException.class,
                () -> ChronicleLogReader.validateInspectionTarget(emptyDir.toFile(), true));
        assertEquals(0L, Files.list(emptyDir).count(), "Rejected empty directory must remain empty");

        Path winRoDir = tempDir.resolve("win-ro-sim");
        writeRecord(winRoDir, "win-entry");
        Path cq4;
        try (Stream<Path> s = Files.list(winRoDir)) {
            cq4 = s.filter(p -> p.toString().endsWith(".cq4")).findFirst().orElseThrow(AssertionError::new);
        }
        assertTrue(cq4.toFile().setWritable(false, false));
        try {
            if (!cq4.toFile().canWrite()) {
                IllegalStateException ex = assertThrows(IllegalStateException.class,
                        () -> ChronicleLogReader.validateInspectionTarget(winRoDir.toFile(), true));
                assertTrue(ex.getMessage().contains("not supported on Windows"), ex.getMessage());
            }
        } finally {
            assertTrue(cq4.toFile().setWritable(true, true));
        }
    }

    private static java.util.Map<String, String> sha256ByFile(Path dir) throws Exception {
        java.util.Map<String, String> digests = new java.util.TreeMap<>();
        for (java.io.File f : java.util.Objects.requireNonNull(dir.toFile().listFiles())) {
            byte[] bytes = Files.readAllBytes(f.toPath());
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) hex.append(String.format("%02x", b & 0xff));
            digests.put(f.getName(), f.length() + ":" + hex);
        }
        return digests;
    }

    private static SubprocessResult runSubprocess(Class<?> mainClass, String... cliArgs) throws Exception {
        return runSubprocessWithProps(mainClass, java.util.Collections.<String>emptyList(), cliArgs);
    }

    private static SubprocessResult runSubprocessWithProps(Class<?> mainClass, java.util.List<String> jvmProps, String... cliArgs) throws Exception {
        String javaBin = java.nio.file.Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        java.util.List<String> cmd = new java.util.ArrayList<>();
        cmd.add(javaBin);
        if (Jvm.majorVersion() >= 9) {
            cmd.addAll(java.util.Arrays.asList(
                    "--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED",
                    "--add-exports=java.base/jdk.internal.ref=ALL-UNNAMED",
                    "--add-exports=java.base/sun.nio.ch=ALL-UNNAMED",
                    "--add-exports=jdk.unsupported/sun.misc=ALL-UNNAMED",
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                    "--add-opens=java.base/java.nio=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED"
            ));
        }
        cmd.addAll(jvmProps);
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(mainClass.getName());
        cmd.addAll(java.util.Arrays.asList(cliArgs));
        Process proc = new ProcessBuilder(cmd).start();
        boolean finished = proc.waitFor(15, java.util.concurrent.TimeUnit.SECONDS);
        if (!finished) {
            proc.destroyForcibly();
            proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
            fail("Subprocess timed out and had to be killed: " + mainClass.getSimpleName());
        }
        assertFalse(proc.isAlive(), "Subprocess must have terminated");
        String out = drainUtf8(proc.getInputStream());
        String err = drainUtf8(proc.getErrorStream());
        return new SubprocessResult(proc.exitValue(), out, err);
    }

    private static String drainUtf8(java.io.InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        int n;
        while ((n = in.read(chunk)) >= 0) {
            buf.write(chunk, 0, n);
        }
        return new String(buf.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static final class SubprocessResult {
        final int exitCode;
        final String out;
        final String err;

        SubprocessResult(int exitCode, String out, String err) {
            this.exitCode = exitCode;
            this.out = out;
            this.err = err;
        }
    }
}
