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
package net.emustudio.plugins.cpu.intel8080;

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
