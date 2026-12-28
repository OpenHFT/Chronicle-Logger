/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static net.openhft.chronicle.logger.ChronicleLogConfig.PLACEHOLDER_END;
import static net.openhft.chronicle.logger.ChronicleLogConfig.PLACEHOLDER_START;

/** Expands one configuration file, sharing completed values across its entries. */
final class PlaceholderResolver {
    private final Properties local;
    private final String pid;
    private final Map<String, String> resolved = new HashMap<>();
    private final Set<String> active = new HashSet<>();
    private final Deque<Frame> pending = new ArrayDeque<>();

    PlaceholderResolver(Properties local, String pid) {
        this.local = local;
        this.pid = pid;
    }

    String resolve(String key) {
        if (!resolved.containsKey(key))
            begin(key, local.getProperty(key));

        while (!pending.isEmpty()) {
            Frame frame = pending.peek();
            int start = frame.text.indexOf(PLACEHOLDER_START, frame.offset);
            int end = start < 0 ? -1 : frame.text.indexOf(PLACEHOLDER_END, start + 2);
            if (end < 0) {
                String value = frame.result.append(frame.text, frame.offset, frame.text.length()).toString();
                // A replacement ending in '$' can join a following '{name}'.
                if (frame.substituted && value.contains(PLACEHOLDER_START)) {
                    frame.restart(value.replace("${pid}", pid));
                } else {
                    resolved.put(frame.key, value);
                    active.remove(frame.key);
                    pending.pop();
                }
                continue;
            }

            String dependency = frame.text.substring(start + 2, end);
            String replacement = resolved.get(dependency);
            if (replacement == null) {
                String raw = local.getProperty(dependency);
                if (raw == null)
                    raw = System.getProperties().getProperty(dependency);
                if (raw != null) {
                    begin(dependency, raw);
                    continue;
                }
            }

            frame.result.append(frame.text, frame.offset, start);
            if (replacement == null) {
                frame.result.append(frame.text, start, end + 1);
            } else {
                frame.result.append(replacement);
                frame.substituted = true;
            }
            frame.offset = end + 1;
        }
        return resolved.get(key);
    }

    void begin(String key, String text) {
        if (!active.add(key))
            throw new IllegalArgumentException("Circular placeholder reference to " + key);
        pending.push(new Frame(key, text.replace("${pid}", pid)));
    }

    private static final class Frame {
        final String key;
        final StringBuilder result = new StringBuilder();
        String text;
        int offset;
        boolean substituted;

        Frame(String key, String text) {
            this.key = key;
            this.text = text;
        }

        void restart(String value) {
            text = value;
            result.setLength(0);
            offset = 0;
            substituted = false;
        }
    }
}
