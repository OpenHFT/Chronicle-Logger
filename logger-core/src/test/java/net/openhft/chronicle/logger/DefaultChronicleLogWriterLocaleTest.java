/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import net.openhft.chronicle.core.OS;
import net.openhft.chronicle.core.io.IOTools;
import net.openhft.chronicle.core.util.Time;
import net.openhft.chronicle.queue.ChronicleQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The stderr fallback used once the queue is closed must print ISO timestamps whatever the default locale.
 */
class DefaultChronicleLogWriterLocaleTest {

    // 2024-06-15T12:30:45.123Z
    private static final long TIMESTAMP = 1718454645123L;
    private static final String EXPECTED = "2024-06-15 12:30:45.123 [main] INFO my.logger - hello";

    private String basePath;
    private Locale savedLocale;
    private TimeZone savedTimeZone;

    @BeforeEach
    void setUp() throws Exception {
        Path path = Paths.get(OS.getTarget(), "chronicle-logger-locale-" + Time.uniqueId());
        Files.createDirectories(path);
        basePath = path.toString();
        savedLocale = Locale.getDefault();
        savedTimeZone = TimeZone.getDefault();
    }

    @AfterEach
    void tearDown() {
        Locale.setDefault(savedLocale);
        TimeZone.setDefault(savedTimeZone);
        IOTools.deleteDirWithFiles(basePath);
    }

    @Test
    void buddhistCalendarLocalePrintsGregorianYear() throws Exception {
        assertFallbackIsIso("th-TH");
    }

    @Test
    void thaiDigitsLocalePrintsAsciiDigits() throws Exception {
        assertFallbackIsIso("th-TH-u-nu-thai");
    }

    @Test
    void arabicDigitsLocalePrintsAsciiDigits() throws Exception {
        assertFallbackIsIso("ar-SA-u-nu-arab");
    }

    @Test
    void japaneseCalendarLocalePrintsGregorianYear() throws Exception {
        assertFallbackIsIso("ja-JP-u-ca-japanese");
    }

    private void assertFallbackIsIso(String languageTag) throws Exception {
        Locale.setDefault(Locale.forLanguageTag(languageTag));
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        ChronicleQueue cq = ChronicleQueue.singleBuilder(basePath).build();
        cq.close();
        ChronicleLogWriter writer = new DefaultChronicleLogWriter(cq);

        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream savedErr = System.err;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        // the formatter is a ThreadLocal, so use a fresh thread to pick up the default locale set above
        Thread thread = new Thread(() -> {
            try {
                writer.write(ChronicleLogLevel.INFO, TIMESTAMP, "main", "my.logger", "hello");
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        try {
            System.setErr(new PrintStream(captured, true, "UTF-8"));
            thread.start();
            thread.join();
        } finally {
            System.setErr(savedErr);
        }
        if (failure.get() != null)
            throw new AssertionError(failure.get());

        String out = new String(captured.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(out.startsWith(EXPECTED), languageTag + " printed: " + out);
    }
}
