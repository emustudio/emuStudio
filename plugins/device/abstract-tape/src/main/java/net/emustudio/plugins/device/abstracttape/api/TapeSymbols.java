/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.api;

import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;

import java.util.List;

/**
 * Symbols of a tape for the debugger. A CPU registers them, because only the CPU knows the role of the tape.
 */
public final class TapeSymbols {
    private static final ValueType<Long> POSITION = ValueType.number(31);

    private TapeSymbols() {
    }

    /**
     * Registers the function {@code name(n)}, which returns the text of the cell {@code n} (empty for an empty cell), and
     * the value {@code name_pos}, the position of the head.
     *
     * @param debugging debugging of the computer
     * @param name      role of the tape in lower case, e.g. {@code input}
     * @param tape      tape
     */
    public static void register(Debugging debugging, String name, AbstractTapeContext tape) {
        debugging.register(Symbol.function(name, "Symbol in a cell of the " + name + " tape", ValueType.TEXT,
                List.of(POSITION),
                arguments -> tape.getSymbolAt((int) arguments.number(0)).map(TapeSymbol::toText).orElse("")));
        debugging.register(Symbol.value(name + "_pos", "Position of the head on the " + name + " tape", POSITION,
                tape::getHeadPosition));
    }
}
