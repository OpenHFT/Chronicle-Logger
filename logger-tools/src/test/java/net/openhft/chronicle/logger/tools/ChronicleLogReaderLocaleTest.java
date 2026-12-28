/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger.tools;

import net.openhft.chronicle.logger.ChronicleLogLevel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * ChroniCat / ChroniTail output must print ISO timestamps whatever the default locale.
 */
class ChronicleLogReaderLocaleTest {

    // 2024-06-15T12:30:45.123Z
    private static final long TIMESTAMP = 1718454645123L;
    private static final String EXPECTED = "2024-06-15 12:30:45.123 [INFO] [main] [my.logger] hello 1";

    private Locale savedLocale;
    private TimeZone savedTimeZone;

    @BeforeEach
    void setUp() {
        savedLocale = Locale.getDefault();
        savedTimeZone = TimeZone.getDefault();
    }

    @AfterEach
    void tearDown() {
        Locale.setDefault(savedLocale);
        TimeZone.setDefault(savedTimeZone);
    }

    @Test
    void buddhistCalendarLocalePrintsGregorianYear() throws Exception {
        assertPrintfIsIso("th-TH");
    }

    @Test
    void thaiDigitsLocalePrintsAsciiDigits() throws Exception {
        assertPrintfIsIso("th-TH-u-nu-thai");
    }

    @Test
    void arabicDigitsLocalePrintsAsciiDigits() throws Exception {
        assertPrintfIsIso("ar-SA-u-nu-arab");
    }

    @Test
    void japaneseCalendarLocalePrintsGregorianYear() throws Exception {
        assertPrintfIsIso("ja-JP-u-ca-japanese");
    }

    private void assertPrintfIsIso(String languageTag) throws Exception {
        Locale.setDefault(Locale.forLanguageTag(languageTag));
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        // the formatter is static, so load ChronicleLogReader afresh to initialise it under the locale set above
        List<URL> urls = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator))
            urls.add(new File(entry).toURI().toURL());
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream savedOut = System.out;
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getSystemClassLoader().getParent())) {
            Class<?> readerClass = Class.forName(ChronicleLogReader.class.getName(), true, loader);
            Class<?> levelClass = Class.forName(ChronicleLogLevel.class.getName(), true, loader);
            Object info = levelClass.getField("INFO").get(null);
            Method printf = readerClass.getMethod("printf",
                    long.class, levelClass, String.class, String.class, String.class, Throwable.class, Object[].class);
            System.setOut(new PrintStream(captured, true, "UTF-8"));
            printf.invoke(null, TIMESTAMP, info, "my.logger", "main", "hello {}", null, new Object[]{1});
        } finally {
            System.setOut(savedOut);
        }

        String out = new String(captured.toByteArray(), StandardCharsets.UTF_8).trim();
        assertEquals(EXPECTED, out, languageTag);
    }
}
