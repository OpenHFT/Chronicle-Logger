/*
 * Copyright 2013-2026 chronicle.software; SPDX-License-Identifier: Apache-2.0
 */
package net.openhft.chronicle.logger;

import net.openhft.chronicle.core.Jvm;
import net.openhft.chronicle.queue.ChronicleQueue;
import net.openhft.chronicle.queue.RollCycles;
import net.openhft.chronicle.queue.impl.single.SingleChronicleQueueBuilder;
import net.openhft.chronicle.wire.WireType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Configuration for creating Chronicle Queues used by log appenders.
 *
 * <p>Options mirror the {@link SingleChronicleQueueBuilder} settings so that
 * queues created by {@link #build(String, String)} have a predictable layout.</p>
 */
public class LogAppenderConfig {

    private static final String[] KEYS = new String[]{
            "blockSize",
            "bufferCapacity",
            "rollCycle"
    };

    /** Size in bytes of each queue data block; zero or less keeps the queue builder default. */
    private int blockSize;

    /** Capacity in bytes of the queue write buffer; zero or less keeps the queue builder default. */
    private long bufferCapacity;

    /**
     * Name of a roll cycle registered with {@link RollCycles#all()}, ignoring case.
     * {@code null} keeps the queue builder default.
     */
    private String rollCycle;

    public LogAppenderConfig() {
    }

    public int getBlockSize() {
        return this.blockSize;
    }

    public void setBlockSize(int blockSize) {
        this.blockSize = blockSize;
    }

    public long getBufferCapacity() {
        return this.bufferCapacity;
    }

    public void setBufferCapacity(long bufferCapacity) {
        this.bufferCapacity = bufferCapacity;
    }

    public String getRollCycle() {
        return rollCycle;
    }

    public void setRollCycle(String rollCycle) {
        this.rollCycle = rollCycle;
    }

    public String[] keys() {
        return KEYS;
    }

    /**
     * Builds a queue at {@code path} using this configuration.
     *
     * <p>A {@code blockSize} or {@code bufferCapacity} of zero or less, and a
     * {@code null} roll cycle, leave the {@link SingleChronicleQueueBuilder}
     * default in place. Wire type and roll cycle names ignore case in every
     * locale.</p>
     *
     * @param path directory for the queue
     * @param wireType name of the {@link WireType}, ignoring case, or {@code null} for {@link WireType#BINARY_LIGHT}
     * @return the configured queue
     * @throws IllegalArgumentException if {@code wireType} or the roll cycle does not name a registered value
     */
    public ChronicleQueue build(String path, String wireType) {
        WireType wireTypeEnum = wireType != null
                ? WireType.valueOf(wireType.trim().toUpperCase(Locale.ROOT))
                : WireType.BINARY_LIGHT;
        SingleChronicleQueueBuilder builder = ChronicleQueue.singleBuilder(path)
                .wireType(wireTypeEnum);
        if (blockSize > 0)
            builder.blockSize(blockSize);
        if (bufferCapacity > 0)
            builder.bufferCapacity(bufferCapacity);
        if (rollCycle != null)
            builder.rollCycle(RollCycles.valueOfEnum(rollCycle.trim().toUpperCase(Locale.ROOT)));
        return builder.build();
    }

    /**
     * Reads configuration values from a {@link Properties} object.
     * Only keys starting with {@code prefix}, when supplied, are considered.
     */
    public void setProperties(@NotNull final Properties properties, @Nullable final String prefix) {
        for (final Map.Entry<Object, Object> entry : properties.entrySet()) {
            final String name = entry.getKey().toString();
            final String value = entry.getValue().toString();

            if (prefix != null && !prefix.isEmpty()) {
                if (name.startsWith(prefix)) {
                    setProperty(name.substring(prefix.length()), value);
                }
            } else {
                setProperty(name, value);
            }
        }
    }

    /**
     * Sets a single property by reflection. Leading and trailing whitespace is ignored for numeric
     * and boolean values. Boolean values accept {@code true/t/yes/y/on/1} and
     * {@code false/f/no/n/off/0} (case-insensitive); unrecognised boolean or malformed numeric
     * values emit a warning and keep the prior value. Unknown properties are ignored.
     */
    public void setProperty(@NotNull final String propName, final String propValue) {
        try {
            final PropertyDescriptor property = new PropertyDescriptor(propName, this.getClass());
            final Method method = property.getWriteMethod();
            final Class<?> type = method.getParameterTypes()[0];

            if (type == null || propValue == null || propValue.isEmpty()) {
                return;
            }
            if (type == int.class) {
                method.invoke(this, Integer.parseInt(propValue.trim()));

            } else if (type == long.class) {
                method.invoke(this, Long.parseLong(propValue.trim()));

            } else if (type == boolean.class) {
                final Boolean parsed = parseBooleanValue(propValue);
                if (parsed == null) {
                    Jvm.warn().on(getClass(), "Unable to parse boolean property '" + propName
                            + "'='" + propValue + "'; keeping default");
                    return;
                }
                method.invoke(this, parsed);

            } else if (type == String.class) {
                method.invoke(this, propValue);
            }
        } catch (Exception e) {
            Jvm.warn().on(getClass(), "Unable to set property '" + propName
                    + "' to '" + propValue + "': " + e.getMessage());
        }
    }

    @Nullable
    static Boolean parseBooleanValue(@NotNull final String propValue) {
        final String normalized = propValue.trim().toLowerCase(Locale.ROOT);
        switch (normalized) {
            case "true":
            case "t":
            case "yes":
            case "y":
            case "on":
            case "1":
                return Boolean.TRUE;
            case "false":
            case "f":
            case "no":
            case "n":
            case "off":
            case "0":
                return Boolean.FALSE;
            default:
                return null;
        }
    }
}
