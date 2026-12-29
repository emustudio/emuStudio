/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.PluginSetting;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Converts values of settings from and to the text which the user types.
 */
final class SettingValues {

    private SettingValues() {
    }

    /**
     * Reads a value from text.
     *
     * @param type type of the value; not a list
     * @param text text typed by the user
     * @return value of the Java type of the setting type
     * @throws IllegalArgumentException with a message for the user if the text is not a value of the type
     */
    static Object parse(PluginSetting.Type type, String text) {
        switch (type) {
            case STRING:
                return text;
            case INTEGER:
                try {
                    return Numbers.parseLong(text.trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Enter a whole number, such as 31, 0x1F, 1Fh or 0b11111", e);
                }
            case FLOAT:
                return parseFloat(text.trim());
            case BOOLEAN:
                if (text.trim().equalsIgnoreCase("true")) {
                    return true;
                }
                if (text.trim().equalsIgnoreCase("false")) {
                    return false;
                }
                throw new IllegalArgumentException("Enter true or false");
            case FILE:
            case DIRECTORY:
                try {
                    return Path.of(text.trim());
                } catch (InvalidPathException e) {
                    throw new IllegalArgumentException("Enter a valid path: " + e.getReason(), e);
                }
            case LOCAL_DATE:
                return parseTemporal(type, text, LocalDate::parse);
            case LOCAL_TIME:
                return parseTemporal(type, text, LocalTime::parse);
            case LOCAL_DATE_TIME:
                return parseTemporal(type, text, LocalDateTime::parse);
            case OFFSET_DATE_TIME:
                return parseTemporal(type, text, OffsetDateTime::parse);
            default:
                throw new IllegalArgumentException("Type " + type + " cannot be typed");
        }
    }

    /**
     * Checks if a setting can have a value.
     *
     * @param setting declared setting
     * @param value   value
     * @return value of the Java type of the setting
     * @throws IllegalArgumentException with a message for the user if the setting cannot have the value
     */
    static Object check(PluginSetting setting, Object value) {
        try {
            return setting.convert(value);
        } catch (IllegalArgumentException e) {
            String message = e.getCause() instanceof IllegalArgumentException ? e.getCause().getMessage() : e.getMessage();
            throw new IllegalArgumentException(Character.toUpperCase(message.charAt(0)) + message.substring(1), e);
        }
    }

    static Optional<Object> stored(PluginSettings settings, PluginSetting setting) {
        Optional<?> value = setting.getType() == PluginSetting.Type.LIST
                ? settings.getList(setting.getName(), setting.getItemType().getJavaType())
                : settings.get(setting.getName(), setting.getType().getJavaType());
        return value.map(Object.class::cast);
    }

    /**
     * Shows a value as text, which {@link #parse(PluginSetting.Type, String)} reads back if it is not a list.
     *
     * @param setting declared setting
     * @param value   value of the setting or of its item, or null
     * @return text; empty for null
     */
    static String format(PluginSetting setting, Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof List) {
            return ((List<?>) value).stream().map(item -> format(setting, item)).collect(Collectors.joining(", "));
        }
        if (setting.isHexadecimal() && (Long) value >= 0) {
            return String.format("0x%02X", (Long) value);
        }
        return value.toString();
    }

    /**
     * Returns an example of a value, for types whose format is not obvious.
     *
     * @param type setting type
     * @return example in the format which the user must type
     */
    static Optional<String> example(PluginSetting.Type type) {
        switch (type) {
            case LOCAL_DATE:
                return Optional.of("1975-01-31");
            case LOCAL_TIME:
                return Optional.of("23:59:59");
            case LOCAL_DATE_TIME:
                return Optional.of("1975-01-31T23:59:59");
            case OFFSET_DATE_TIME:
                return Optional.of("1975-01-31T23:59:59+01:00");
            default:
                return Optional.empty();
        }
    }

    /**
     * Returns the value stored for a cleared item of a list with labels, see {@link PluginSetting#getItemLabels()}.
     */
    static Object emptyItem(PluginSetting.Type type) {
        switch (type) {
            case STRING:
                return "";
            case INTEGER:
                return 0L;
            case FLOAT:
                return 0.0;
            case BOOLEAN:
                return false;
            case FILE:
            case DIRECTORY:
                return Path.of("");
            default:
                throw new IllegalArgumentException("Type " + type + " has no empty value");
        }
    }

    static boolean isTemporal(PluginSetting.Type type) {
        return example(type).isPresent();
    }

    private static Object parseFloat(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            try {
                return (double) Numbers.parseLong(text); // e.g. 0x1F
            } catch (NumberFormatException ignored) {
                throw new IllegalArgumentException("Enter a number, such as 2.5", e);
            }
        }
    }

    private static Object parseTemporal(PluginSetting.Type type, String text, Function<String, ?> parser) {
        try {
            return parser.apply(text.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Enter a value such as " + example(type).orElseThrow(), e);
        }
    }
}
