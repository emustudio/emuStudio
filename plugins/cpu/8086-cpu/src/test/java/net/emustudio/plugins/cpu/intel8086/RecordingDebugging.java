/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Expression;
import net.emustudio.emulib.application.debugging.ExpressionException;
import net.emustudio.emulib.application.debugging.Symbol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Remembers what the CPU registered in the debugger.
 */
final class RecordingDebugging implements Debugging {
    final Map<String, Symbol<?>> symbols = new HashMap<>();
    final List<Map.Entry<String, String>> columns = new ArrayList<>(DEFAULT_DEBUG_COLUMNS);
    final List<String> statusEntries = new ArrayList<>();

    @Override
    public void register(Symbol<?> symbol) {
        if (symbols.put(symbol.getName(), symbol) != null) {
            throw new IllegalArgumentException("Symbol " + symbol.getName() + " is already registered");
        }
    }

    @Override
    public void clearDebugColumns() {
        columns.clear();
    }

    @Override
    public void addDebugColumn(String title, String expression) {
        columns.add(Map.entry(title, expression));
    }

    @Override
    public void addStatusEntry(String group, String label, String expression) {
        statusEntries.add(group + "/" + label + "=" + expression);
    }

    /**
     * Knows only calls of registered functions, such as {@code mem(0)}.
     */
    @Override
    public Expression compile(String expression) throws ExpressionException {
        int bracket = expression.indexOf('(');
        String name = bracket < 0 ? expression : expression.substring(0, bracket);
        if (!symbols.containsKey(name)) {
            throw new ExpressionException("Unknown symbol " + name, 0);
        }
        return () -> {
            throw new UnsupportedOperationException();
        };
    }
}
