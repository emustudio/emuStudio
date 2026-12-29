/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.api;

import net.emustudio.emulib.number.Numbers;
import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * A symbol on the tape: a number or a string.
 * <p>
 * As text, a symbol is a number if {@link Numbers#parseInt(String)} accepts it. Other text is a string. A string
 * which would read as a number is written in single or double quotes, e.g. {@code '5'}.
 */
@Immutable
public final class TapeSymbol {
    public final static TapeSymbol EMPTY = new TapeSymbol("");

    public final int number;
    public final String string;
    public final Type type;

    public TapeSymbol(String string) {
        this.string = Objects.requireNonNullElse(string, "");
        this.number = 0;
        this.type = Type.STRING;
    }

    public TapeSymbol(int number) {
        this.number = number;
        this.string = null;
        this.type = Type.NUMBER;
    }

    /**
     * Reads a symbol from text, as described in the class documentation.
     *
     * @param text the text; surrounding whitespace is ignored
     * @return a number or a string; {@link #EMPTY} for blank text
     */
    public static TapeSymbol guess(String text) {
        String trimmed = text.trim();
        if (trimmed.length() >= 2 && isQuote(trimmed.charAt(0)) && trimmed.charAt(trimmed.length() - 1) == trimmed.charAt(0)) {
            return new TapeSymbol(trimmed.substring(1, trimmed.length() - 1));
        }
        if (trimmed.isEmpty()) {
            return EMPTY;
        }
        try {
            return new TapeSymbol(Numbers.parseInt(trimmed));
        } catch (NumberFormatException e) {
            return new TapeSymbol(trimmed);
        }
    }

    public static TapeSymbol fromInt(int number) {
        return new TapeSymbol(number);
    }

    public static TapeSymbol fromString(String s) {
        return new TapeSymbol(s);
    }

    public boolean isEmpty() {
        return type == Type.STRING && string.isEmpty();
    }

    /**
     * Returns text which {@link #guess(String)} reads back as this symbol.
     *
     * @return the text; empty for an empty symbol
     */
    public String toText() {
        if (type == Type.NUMBER || isEmpty() || guess(string).equals(this)) {
            return toString();
        }
        return "'" + string + "'";
    }

    @Override
    public String toString() {
        return (type == Type.NUMBER) ? String.valueOf(number) : string;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        TapeSymbol that = (TapeSymbol) o;
        return number == that.number && Objects.equals(string, that.string) && type == that.type;
    }

    @Override
    public int hashCode() {
        return Objects.hash(number, string, type);
    }

    private static boolean isQuote(char c) {
        return c == '\'' || c == '"';
    }

    public enum Type {
        NUMBER, STRING
    }
}
