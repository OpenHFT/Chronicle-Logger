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
import java.io.UnsupportedEncodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CLI regression tests for {@link ChroniCat} and {@link ChroniTail}.
 */
class ChronicleCliToolsTest {

    @Test
    void chroniCatPrintsUsageWhenNoArgumentsProvided() throws UnsupportedEncodingException {
        PrintStream originalErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err));
        try {
            ChroniCat.main(new String[0]);
        } finally {
            System.setErr(originalErr);
        }
        String output = err.toString("UTF-8");
        assertTrue(output.contains("Usage: ChroniCat"));
    }

    @Test
    void chroniCatPrintsRecordsFromQueue() throws IOException {
        Path queuePath = Files.createTempDirectory("chroni-cat");
        try {
            try (ChronicleQueue queue = ChronicleQueue.singleBuilder(queuePath).wireType(WireType.BINARY_LIGHT).build()) {
                ChronicleLogWriter writer = new DefaultChronicleLogWriter(queue);
                writer.write(
                        ChronicleLogLevel.INFO,
                        System.currentTimeMillis(),
                        "cli-thread",
                        "cli",
                        "test event {} {}",
                        null,
                        "lhs",
                        "rhs");
                writer.close();
            }

            PrintStream originalOut = System.out;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            System.setOut(new PrintStream(out));
            try {
                ChroniCat.main(new String[]{"-w", "binary_light", queuePath.toString()});
            } finally {
                System.setOut(originalOut);
            }
            String output = out.toString("UTF-8");
            assertTrue(output.contains("test event lhs rhs"), "expected formatted message in ChroniCat output");
        } finally {
            IOTools.deleteDirWithFiles(queuePath.toString());
        }
    }

    @Test
    void chroniCatPrintsStackTraceWhenWireTypeMissing() throws UnsupportedEncodingException {
        PrintStream originalErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err));
        try {
            ChroniCat.main(new String[]{"-w"});
        } finally {
            System.setErr(originalErr);
        }
        String output = err.toString("UTF-8");
        assertTrue(output.contains("ArrayIndexOutOfBoundsException"));
    }

    @Test
    void chroniTailPrintsUsageWhenNoArgumentsProvided() throws UnsupportedEncodingException {
        PrintStream originalErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err));
        try {
            ChroniTail.main(new String[0]);
        } finally {
            System.setErr(originalErr);
        }
        String output = err.toString("UTF-8");
        assertTrue(output.contains("Usage: ChroniTail"));
    }

    @Test
    void chroniCatParsesWireTypeUnderTurkishLocale() throws IOException {
        Path queuePath = Files.createTempDirectory("chroni-cat-tr");
        Locale originalLocale = Locale.getDefault();
        try {
            try (ChronicleQueue queue = ChronicleQueue.singleBuilder(queuePath).wireType(WireType.BINARY_LIGHT).build()) {
                ChronicleLogWriter writer = new DefaultChronicleLogWriter(queue);
                writer.write(
                        ChronicleLogLevel.INFO,
                        System.currentTimeMillis(),
                        "cli-thread",
                        "cli",
                        "turkish locale {}",
                        null,
                        "ok");
                writer.close();
            }

            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ByteArrayOutputStream err = new ByteArrayOutputStream();
            System.setOut(new PrintStream(out));
            System.setErr(new PrintStream(err));
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            try {
                ChroniCat.main(new String[]{"-w", "binary_light", queuePath.toString()});
            } finally {
                Locale.setDefault(originalLocale);
                System.setOut(originalOut);
                System.setErr(originalErr);
            }
            assertFalse(err.toString("UTF-8").contains("No enum constant"), err.toString("UTF-8"));
            assertTrue(out.toString("UTF-8").contains("turkish locale ok"), "expected formatted message in ChroniCat output");
        } finally {
            Locale.setDefault(originalLocale);
            IOTools.deleteDirWithFiles(queuePath.toString());
        }
    }

    @Test
    void chroniTailParsesWireTypeUnderTurkishLocale() throws UnsupportedEncodingException {
        // No path after the wire type, so main returns instead of tailing forever.
        PrintStream originalErr = System.err;
        Locale originalLocale = Locale.getDefault();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err));
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            ChroniTail.main(new String[]{"-w", "binary"});
        } finally {
            Locale.setDefault(originalLocale);
            System.setErr(originalErr);
        }
        String output = err.toString("UTF-8");
        assertFalse(output.isEmpty(), "expected ChroniTail to report the missing path");
        assertFalse(output.contains("No enum constant"), output);
    }
}
