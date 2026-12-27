/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.settings;

import net.emustudio.emulib.plugin.PluginSetting;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.function.Function;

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
                    return Long.parseLong(text.trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Enter a whole number", e);
                }
            case FLOAT:
                try {
                    return Double.parseDouble(text.trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Enter a number, such as 2.5", e);
                }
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
     * Shows a value as text, which {@link #parse(PluginSetting.Type, String)} reads back.
     *
     * @param value value, or null
     * @return text; empty for null
     */
    static String format(Object value) {
        return value == null ? "" : value.toString();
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

    static boolean isTemporal(PluginSetting.Type type) {
        return example(type).isPresent();
    }

    private static Object parseTemporal(PluginSetting.Type type, String text, Function<String, ?> parser) {
        try {
            return parser.apply(text.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Enter a value such as " + example(type).orElseThrow(), e);
        }
    }
}
