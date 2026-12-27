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
package net.emustudio.application.debugging;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DebuggingImplTest {
    private final DebuggingImpl debugging = new DebuggingImpl(new AnnotationStore());

    private static Symbol<Long> symbol(String name) {
        return Symbol.value(name, "Test", ValueType.number(8), () -> 1);
    }

    private List<String> columnTitles() {
        return debugging.getDebugColumns().stream()
                .map(DebuggingImpl.Column::getTitle)
                .collect(Collectors.toList());
    }

    @Test
    public void testNamesOfBuiltinsCannotBeRegistered() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> debugging.register(symbol("pc")));
        assertEquals("Symbol 'pc' is built in", e.getMessage());
    }

    @Test
    public void testNameCanBeRegisteredOnce() {
        debugging.register(symbol("a"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> debugging.register(symbol("a")));
        assertEquals("Symbol 'a' is already registered", e.getMessage());
    }

    @Test
    public void testNothingCanBeAddedAfterInitialization() {
        debugging.finishInitialization();

        assertThrows(IllegalStateException.class, () -> debugging.register(symbol("a")));
        assertThrows(IllegalStateException.class, () -> debugging.addDebugColumn("A", "a"));
        assertThrows(IllegalStateException.class, () -> debugging.addStatusEntry("CPU", "A", "a"));
        assertThrows(IllegalStateException.class, debugging::clearDebugColumns);
        assertThrows(IllegalStateException.class, debugging::finishInitialization);
    }

    @Test
    public void testDebuggerHasDefaultColumnsAndThenColumnsOfPlugins() {
        debugging.addDebugColumn("Length", "dec(len())");
        assertEquals(List.of(), debugging.getDebugColumns());

        debugging.finishInitialization();

        List<String> expected = Debugging.DEFAULT_DEBUG_COLUMNS.stream()
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());
        expected.add("Length");
        assertEquals(expected, columnTitles());
    }

    @Test
    public void testPluginCanReplaceDefaultColumns() {
        debugging.clearDebugColumns();
        debugging.addDebugColumn("Where", "hex(addr)");
        debugging.finishInitialization();

        assertEquals(List.of("Where"), columnTitles());
        assertEquals("0x0020", debugging.getDebugColumns().get(0).getExpression().evaluateAt(0x20).getText());
    }

    @Test
    public void testColumnsAndEntriesUseSymbolsRegisteredLater() {
        debugging.addDebugColumn("A", "hex(a)");
        debugging.addStatusEntry("Registers", "A", "a");
        debugging.register(symbol("a"));
        debugging.finishInitialization();

        assertEquals("0x01", debugging.getDebugColumns().get(5).getExpression().evaluate());
        assertEquals("0x01", debugging.getStatusEntries().get(0).getExpression().evaluate());
    }

    @Test
    public void testInvalidColumnShowsTheError() {
        debugging.addDebugColumn("Bad", "1 + foo");
        debugging.finishInitialization();

        CompiledExpression bad = debugging.getDebugColumns().get(5).getExpression();
        assertTrue(bad.getError().isPresent());
        Evaluation value = bad.evaluateAt(0);
        assertTrue(value.isError());
        assertEquals("error: unknown symbol 'foo' (column 5)", value.getText());
    }

    @Test
    public void testStatusEntriesKeepOrderAndKnowWhichAreLive() {
        debugging.addStatusEntry("CPU", "State", "state");
        debugging.addStatusEntry("Registers", "PC", "pc");
        debugging.addStatusEntry("CPU", "Speed", "\"at \" + freq");
        debugging.addStatusEntry("CPU", "Bad", "foo");
        debugging.finishInitialization();

        List<DebuggingImpl.StatusEntry> entries = debugging.getStatusEntries();
        assertEquals(List.of("State", "PC", "Speed", "Bad"), entries.stream()
                .map(DebuggingImpl.StatusEntry::getLabel)
                .collect(Collectors.toList()));
        assertEquals("Registers", entries.get(1).getGroup());
        assertTrue(entries.get(0).getExpression().isLive());
        assertFalse(entries.get(1).getExpression().isLive());
        assertTrue(entries.get(2).getExpression().isLive());
        assertTrue(entries.get(3).getExpression().isLive());
    }

    @Test
    public void testSymbolsForUsersListBuiltinsThenPluginSymbols() {
        debugging.register(Symbol.function("mem", "Byte in memory", ValueType.number(8),
                List.of(ValueType.number(16)), args -> 0));

        List<DebuggingImpl.SymbolHelp> symbols = debugging.getSymbols();

        assertEquals("pc", symbols.get(0).getUsage());
        assertEquals("hex(x, bits)", symbols.get(10).getUsage());
        DebuggingImpl.SymbolHelp mem = symbols.get(symbols.size() - 1);
        assertEquals("mem(number(16))", mem.getUsage());
        assertEquals("number(8)", mem.getType());
        assertEquals("Byte in memory", mem.getDescription());
    }
}
