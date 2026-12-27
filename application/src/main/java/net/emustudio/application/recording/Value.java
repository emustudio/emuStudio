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
package net.emustudio.application.recording;

import net.emustudio.emulib.number.Numbers;
import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * Recorded value of a memory cell or of a transfer between the CPU and a device: an unsigned number with a number of
 * bits, or a text.
 */
@Immutable
public final class Value {
    private final long number;
    private final int bits;
    private final String text;

    private Value(long number, int bits, String text) {
        this.number = number;
        this.bits = bits;
        this.text = text;
    }

    public static Value number(long number, int bits) {
        if (bits < 1 || bits > 64) {
            throw new IllegalArgumentException("Number of bits must be from 1 to 64, but it is " + bits);
        }
        return new Value(number & (-1L >>> (64 - bits)), bits, null);
    }

    public static Value text(String text) {
        return new Value(0, 0, Objects.requireNonNull(text));
    }

    /**
     * @param value value from a plugin; numbers keep the width of their Java type
     * @return recorded value
     */
    public static Value of(Object value) {
        if (value instanceof Byte) {
            return number((Byte) value, 8);
        } else if (value instanceof Short) {
            return number((Short) value, 16);
        } else if (value instanceof Integer) {
            return number((Integer) value, 32);
        } else if (value instanceof Long) {
            return number((Long) value, 64);
        } else if (value instanceof Character) {
            return number((Character) value, 16);
        } else if (value instanceof Boolean) {
            return number((Boolean) value ? 1 : 0, 1);
        }
        return text(String.valueOf(value));
    }

    public boolean isNumber() {
        return text == null;
    }

    public long getNumber() {
        return number;
    }

    /**
     * @return number of bits of a number; 0 for a text
     */
    public int getBits() {
        return bits;
    }

    public String getText() {
        return text;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Value)) {
            return false;
        }
        Value other = (Value) o;
        return number == other.number && bits == other.bits && Objects.equals(text, other.text);
    }

    @Override
    public int hashCode() {
        return Objects.hash(number, bits, text);
    }

    @Override
    public String toString() {
        return isNumber() ? Numbers.formatHex(number, bits) : text;
    }
}
