/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.logger.ChronicleLogLevel;
import net.openhft.chronicle.logger.ChronicleLogWriter;
import net.openhft.chronicle.logger.DefaultChronicleLogWriter;
import net.openhft.chronicle.queue.ChronicleQueue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that {@link ChroniCat} and {@link ChroniTail} refuse a log target for the expected reason
 * and leave its SHA-256 digest and directory contents intact. The message is checked because a tool
 * that failed for another reason, such as a missing class, would also exit with status 1 and leave
 * the file unchanged.
 */
class ChroniCatReadOnlyRefusalSha256Test {

    private static final boolean SUPPORTS_POSIX =
            FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

    private static final String NOT_A_CYCLE_FILE = "Chronicle log file is not a .cq4 cycle file";
    private static final String WINDOWS_REFUSAL = "Read-only Chronicle Queue inspection is not supported on Windows";

    @TempDir
    Path tempDir;

    @Test
    void chroniCatAndChroniTailRefuseReadOnlySentinelFileWithoutModifyingSha256() throws Exception {
        Path sentinel = tempDir.resolve("readonly-sentinel.log");
        Files.write(sentinel, "immutable-chronicle-logger-sentinel".getBytes(StandardCharsets.UTF_8));
        String preHash = sha256Hex(sentinel);
        Set<String> preEntries = listEntries(tempDir);

        setReadOnly(sentinel, false);
        try {
            assertRefused(true, sentinel.toString(), NOT_A_CYCLE_FILE, preHash, sentinel, preEntries, tempDir);
            assertRefused(false, sentinel.toString(), NOT_A_CYCLE_FILE, preHash, sentinel, preEntries, tempDir);
        } finally {
            setWritable(sentinel, false);
        }
    }

    @Test
    void chroniCatAndChroniTailRefuseReadOnlyDirectoryWithCycleFileWithoutModifyingSha256() throws Exception {
        Path roDir = Files.createDirectory(tempDir.resolve("readonly-queue"));
        Path cycleFile = roDir.resolve("20261221.cq4");
        Files.write(cycleFile, "corrupt-or-read-only-cycle-sentinel".getBytes(StandardCharsets.UTF_8));
        String preHash = sha256Hex(cycleFile);
        Set<String> preEntries = listEntries(roDir);

        setReadOnly(cycleFile, false);
        setReadOnly(roDir, true);
        try {
            String reason = OS.isWindows() ? WINDOWS_REFUSAL : "Unexpected magic number";
            assertRefused(true, roDir.toString(), reason, preHash, cycleFile, preEntries, roDir);
            assertRefused(false, roDir.toString(), reason, preHash, cycleFile, preEntries, roDir);
        } finally {
            setWritable(roDir, true);
            setWritable(cycleFile, false);
        }
    }

    /**
     * A valid queue whose only defect is that its files are read-only. Windows refuses it, and other
     * platforms print it. Neither may change the cycle file.
     */
    @Test
    void readOnlyCycleFileOfAValidQueueIsRefusedOnWindowsAndPrintedElsewhere() throws Exception {
        Path queueDir = tempDir.resolve("valid-queue");
        try (ChronicleQueue queue = ChronicleQueue.singleBuilder(queueDir.toFile()).build();
             ChronicleLogWriter writer = new DefaultChronicleLogWriter(queue)) {
            writer.write(ChronicleLogLevel.INFO, System.currentTimeMillis(), "main", "valid-queue", "recorded-entry");
        }
        Path cycleFile;
        try (Stream<Path> s = Files.list(queueDir)) {
            cycleFile = s.filter(p -> p.toString().endsWith(".cq4")).findFirst().orElseThrow(AssertionError::new);
        }
        String preHash = sha256Hex(cycleFile);
        Set<String> preEntries = listEntries(queueDir);

        setReadOnly(cycleFile, false);
        try {
            if (OS.isWindows()) {
                assertRefused(true, queueDir.toString(), WINDOWS_REFUSAL, preHash, cycleFile, preEntries, queueDir);
                assertRefused(false, queueDir.toString(), WINDOWS_REFUSAL, preHash, cycleFile, preEntries, queueDir);
                assertRefused(true, cycleFile.toString(), WINDOWS_REFUSAL, preHash, cycleFile, preEntries, queueDir);
            } else {
                assertPrinted(queueDir.toString(), "recorded-entry");
                assertPrinted(cycleFile.toString(), "recorded-entry");
                assertEquals(preHash, sha256Hex(cycleFile), "ChroniCat modified SHA-256 of " + cycleFile);
                assertEquals(preEntries, listEntries(queueDir), "ChroniCat altered directory contents of " + queueDir);
            }
        } finally {
            setWritable(cycleFile, false);
        }
    }

    private static void assertPrinted(String targetArg, String expected) throws Exception {
        AtomicInteger exitCode = new AtomicInteger(0);
        PrintStream savedOut = System.out;
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        IntConsumer savedExit = ChroniCat.exitHandler;
        try {
            System.setOut(new PrintStream(outBuf, true, "UTF-8"));
            ChroniCat.exitHandler = exitCode::set;
            ChroniCat.main(new String[]{targetArg});
        } finally {
            System.setOut(savedOut);
            ChroniCat.exitHandler = savedExit;
        }
        String stdout = new String(outBuf.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(0, exitCode.get(), "ChroniCat failed to read " + targetArg);
        assertTrue(stdout.contains(expected), "ChroniCat did not print the entry in " + targetArg + ", stdout=" + stdout);
    }

    private static void assertRefused(boolean cat,
                                      String targetArg,
                                      String expectedReason,
                                      String preHash,
                                      Path hashedFile,
                                      Set<String> preEntries,
                                      Path checkedDir) throws Exception {
        AtomicInteger exitCode = new AtomicInteger(-999);
        PrintStream savedErr = System.err;
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        IntConsumer savedCatExit = ChroniCat.exitHandler;
        IntConsumer savedTailExit = ChroniTail.exitHandler;
        try {
            System.setErr(new PrintStream(errBuf, true, "UTF-8"));
            if (cat) {
                ChroniCat.exitHandler = exitCode::set;
                ChroniCat.main(new String[]{targetArg});
            } else {
                ChroniTail.exitHandler = exitCode::set;
                ChroniTail.main(new String[]{targetArg});
            }
        } finally {
            System.setErr(savedErr);
            ChroniCat.exitHandler = savedCatExit;
            ChroniTail.exitHandler = savedTailExit;
        }
        String stderr = new String(errBuf.toByteArray(), StandardCharsets.UTF_8);
        String tool = cat ? "ChroniCat" : "ChroniTail";
        assertEquals(1, exitCode.get(), tool + " expected exit status 1 for " + targetArg + ", stderr=" + stderr);
        assertTrue(stderr.contains(expectedReason), tool + " expected \"" + expectedReason + "\" for " + targetArg + ", stderr=" + stderr);
        assertEquals(preHash, sha256Hex(hashedFile), tool + " modified SHA-256 of " + hashedFile);
        assertEquals(preEntries, listEntries(checkedDir), tool + " altered directory contents of " + checkedDir);
    }

    private static void setReadOnly(Path path, boolean isDir) throws IOException {
        if (!path.toFile().setReadOnly()) {
            // Best effort on filesystems that restrict setReadOnly
        }
        if (SUPPORTS_POSIX) {
            Set<PosixFilePermission> perms = isDir
                    ? EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE)
                    : EnumSet.of(PosixFilePermission.OWNER_READ);
            Files.setPosixFilePermissions(path, perms);
        }
    }

    private static void setWritable(Path path, boolean isDir) throws IOException {
        if (SUPPORTS_POSIX) {
            Set<PosixFilePermission> perms = isDir
                    ? EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
                    : EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(path, perms);
        }
        path.toFile().setWritable(true, true);
    }

    private static Set<String> listEntries(Path dir) throws IOException {
        Set<String> names = new TreeSet<>();
        try (Stream<Path> s = Files.list(dir)) {
            s.forEach(p -> names.add(p.getFileName().toString()));
        }
        return names;
    }

    private static String sha256Hex(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(Files.readAllBytes(file));
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
