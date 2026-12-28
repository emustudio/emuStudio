/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.PluginSettings;

import java.util.EnumMap;
import java.util.Map;

final class TzxTiming {
    static final String TURBO_KEY = "tzx_turbo";
    static final int MAX_FIELD = 0xffff;
    final boolean turbo;
    private final Map<Field, Integer> values;
    TzxTiming(boolean turbo, Map<Field, Integer> values) {
        this.turbo = turbo;
        for (Map.Entry<Field, Integer> entry : values.entrySet()) {
            Field field = entry.getKey();
            int value = entry.getValue();
            if (value < field.minimum || value > MAX_FIELD) {
                throw new IllegalArgumentException(field.key + " must be between " + field.minimum + " and " + MAX_FIELD);
            }
        }
        this.values = Map.copyOf(values);
    }

    static TzxTiming read(PluginSettings settings) {
        Map<Field, Integer> values = new EnumMap<>(Field.class);
        for (Field field : Field.values()) {
            settings.getInt(field.key).ifPresent(value -> values.put(field, value));
        }
        return new TzxTiming(settings.getBoolean(TURBO_KEY).orElse(false), values);
    }

    int get(Field field) {
        return values.getOrDefault(field, field.defaultValue);
    }

    enum Field {
        PAUSE("tzx_pause_ms", 1000, 0),
        PILOT_LENGTH("tzx_pilot_pulse", 2168, 1),
        PILOT_COUNT("tzx_pilot_pulses", 3223, 0),
        SYNC1_LENGTH("tzx_sync1_pulse", 667, 1),
        SYNC2_LENGTH("tzx_sync2_pulse", 735, 1),
        ZERO_LENGTH("tzx_zero_pulse", 855, 1),
        ONE_LENGTH("tzx_one_pulse", 1710, 1),
        TONE_LENGTH("tzx_tone_pulse", 2168, 1),
        TONE_COUNT("tzx_tone_pulses", 0, 0);

        final String key;
        final int defaultValue;
        final int minimum;

        Field(String key, int defaultValue, int minimum) {
            this.key = key;
            this.defaultValue = defaultValue;
            this.minimum = minimum;
        }
    }
}
