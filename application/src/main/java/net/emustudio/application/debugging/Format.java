/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import java.util.Arrays;
import java.util.Optional;

/**
 * Formats which the user can choose for the value of an expression. Each one is a function around the expression, e.g.
 * {@code hex(a + 1)}.
 */
public enum Format {
    DEFAULT("Default", null),
    HEXADECIMAL("Hexadecimal", Builtin.HEX),
    DECIMAL("Decimal", Builtin.DEC),
    SIGNED("Signed decimal", Builtin.SDEC),
    OCTAL("Octal", Builtin.OCT),
    BINARY("Binary", Builtin.BIN),
    CHARACTER("Character", Builtin.CHR),
    FLOAT("Floating point", Builtin.FLT);

    private final String title;
    private final Builtin function;

    Format(String title, Builtin function) {
        this.title = title;
        this.function = function;
    }

    static Optional<Format> of(Builtin function) {
        return Arrays.stream(values()).filter(format -> format.function == function).findFirst();
    }

    /**
     * @param value expression without a format
     * @param bits  expression for the number of bits; null if it is not known
     */
    String apply(String value, String bits) {
        if (function == null) {
            return value;
        }
        boolean useBits = bits != null && function.hasBitsParameter() && this != FLOAT; // which has only 32 or 64
        return function.name + "(" + value + (useBits ? ", " + bits : "") + ")";
    }

    @Override
    public String toString() {
        return title;
    }
}
