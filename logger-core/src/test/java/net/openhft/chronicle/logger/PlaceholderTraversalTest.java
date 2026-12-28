/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlaceholderTraversalTest {
    @Test
    void activeKeysCannotBeScheduledTwice() {
        PlaceholderResolver resolver = new PlaceholderResolver(new Properties(), "1");
        resolver.begin("outer", "first literal");
        resolver.begin("inner", "second literal");
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> resolver.begin("outer", "third literal"));
        assertEquals("Circular placeholder reference to outer", failure.getMessage());
    }

    @Test
    void longPathsDoNotDependOnTheJavaStack() {
        Properties properties = new Properties();
        properties.setProperty("path.2048", "logs");
        for (int i = 2047; i >= 0; i--)
            properties.setProperty("path." + i, "${path." + (i + 1) + "}");
        PlaceholderResolver resolver = new PlaceholderResolver(properties, "1");
        assertEquals("logs", resolver.resolve("path.0"));
        assertEquals("logs", resolver.resolve("path.1"));
    }
}
