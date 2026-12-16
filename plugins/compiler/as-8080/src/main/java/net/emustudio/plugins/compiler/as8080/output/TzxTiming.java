/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.output;

import net.emustudio.emulib.application.settings.PluginSettings;

import java.util.EnumMap;
import java.util.Map;

final class TzxTiming {
    static final String TURBO_KEY = "tzxTurbo";
    static final int MAX_FIELD = 0xffff;

    enum Field {
        PAUSE("tzxPauseMs", "Pause (ms)", 1000, 0),
        PILOT_LENGTH("tzxPilotPulse", "Pilot pulse (T-states)", 2168, 1),
        PILOT_COUNT("tzxPilotPulses", "Pilot pulse count", 3223, 0),
        SYNC1_LENGTH("tzxSync1Pulse", "First sync pulse (T-states)", 667, 1),
        SYNC2_LENGTH("tzxSync2Pulse", "Second sync pulse (T-states)", 735, 1),
        ZERO_LENGTH("tzxZeroPulse", "Zero bit pulse (T-states)", 855, 1),
        ONE_LENGTH("tzxOnePulse", "One bit pulse (T-states)", 1710, 1),
        TONE_LENGTH("tzxTonePulse", "Pure tone pulse (T-states)", 2168, 1),
        TONE_COUNT("tzxTonePulses", "Pure tone pulse count (0 disables)", 0, 0);

        final String key;
        final String label;
        final int defaultValue;
        final int minimum;

        Field(String key, String label, int defaultValue, int minimum) {
            this.key = key;
            this.label = label;
            this.defaultValue = defaultValue;
            this.minimum = minimum;
        }
    }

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
}
