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
package net.emustudio.plugins.memory.ram.api;

import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * A constant of a RAM program: a number or a string.
 */
@Immutable
public final class RamValue {
    private final Type type;
    private final int number;
    private final String string;

    private RamValue(Type type, int number, String string) {
        this.type = type;
        this.number = number;
        this.string = string;
    }

    public static RamValue number(int number) {
        return new RamValue(Type.NUMBER, number, null);
    }

    public static RamValue string(String string) {
        return new RamValue(Type.STRING, 0, Objects.requireNonNull(string));
    }

    public Type getType() {
        return type;
    }

    /**
     * Returns the number.
     *
     * @return the number
     * @throws IllegalStateException if the value is a string
     */
    public int getNumber() {
        if (type != Type.NUMBER) {
            throw new IllegalStateException("The value is not a number: " + this);
        }
        return number;
    }

    /**
     * Returns the string.
     *
     * @return the string, without quotes
     * @throws IllegalStateException if the value is a number
     */
    public String getString() {
        if (type != Type.STRING) {
            throw new IllegalStateException("The value is not a string: " + this);
        }
        return string;
    }

    /**
     * Returns the value as in the source code: a decimal number, or a string in quotes.
     *
     * @return the text of the value
     */
    @Override
    public String toString() {
        return (type == Type.NUMBER) ? String.valueOf(number) : "'" + string + "'";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        RamValue that = (RamValue) o;
        return type == that.type && number == that.number && Objects.equals(string, that.string);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, number, string);
    }

    public enum Type {
        NUMBER, STRING
    }
}
