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
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.*;

public class MemoryTableModelTest {
    private final MemoryContextImpl memory = new MemoryContextImpl(2, 0x8000);
    private final MemoryTableModel model = new MemoryTableModel(memory);

    @Test
    public void testRowsHaveAddressAnd16Cells() {
        assertEquals(0x1000, model.getRowCount());
        assertEquals(17, model.getColumnCount());
        assertEquals("Address", model.getColumnName(0));
        assertEquals("0", model.getColumnName(1));
        assertEquals("F", model.getColumnName(16));
        assertEquals("0x0120", model.getText(0x12, 0));
        assertFalse(model.isEditable(0x12, 0));
        assertEquals(0x123, MemoryTableModel.address(MemoryTableModel.row(0x123), MemoryTableModel.column(0x123)));
    }

    @Test
    public void testCellsShowHexadecimalValuesOrCharacters() {
        memory.write(0x21, (byte) 0x41);
        memory.write(0x22, (byte) 0x0A);

        assertEquals("41", model.getText(2, 2));
        assertEquals("0A", model.getText(2, 3));
        model.setAscii(true);
        assertEquals("A", model.getText(2, 2));
        assertEquals(".", model.getText(2, 3));
    }

    @Test
    public void testEditedCellIsWrittenToShownBank() {
        model.setBank(1);

        model.setText(0, 1, "3E");

        assertEquals(0x3E, memory.peekBank(1, 0));
        assertEquals(0, memory.peekBank(0, 0));
        assertEquals(0, memory.getSelectedBank());
        assertEquals("3E", model.getText(0, 1));
    }

    @Test
    public void testCellAcceptsNumbersInAnyRadix() {
        assertEquals(0x0A, MemoryTableModel.parseValue("a", false));
        assertEquals(0x3E, MemoryTableModel.parseValue(" 3e ", false));
        assertEquals(0x3E, MemoryTableModel.parseValue("0x3E", false));
        assertEquals(62, MemoryTableModel.parseValue("62d", false));
        assertEquals(5, MemoryTableModel.parseValue("101b", false));
        assertEquals((byte) 0xFF, MemoryTableModel.parseValue("255d", false));
        assertEquals((byte) 0xFF, MemoryTableModel.parseValue("-1", false));
    }

    @Test
    public void testCellInAsciiViewAcceptsCharacter() {
        assertEquals('7', MemoryTableModel.parseValue("7", true));
        assertEquals(0x37, MemoryTableModel.parseValue("0x37", true));
    }

    @Test
    public void testCellRejectsValuesOutOfByte() {
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("256d", false));
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("-129", false));
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("xyz", false));
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("", false));
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("\u0100", true));
    }

    @Test
    public void testRomCellIsMutedAndReadOnly() {
        memory.setReadOnly(new AddressRange(0x10, 0x10), true);

        assertEquals(Set.of(Style.MONOSPACE, Style.MUTED), model.getStyle(1, 1));
        assertFalse(model.isEditable(1, 1));
        assertThrows(IllegalArgumentException.class, () -> model.setText(1, 1, "1"));
        assertEquals(Set.of(Style.MONOSPACE), model.getStyle(1, 2));
        assertTrue(model.isEditable(1, 2));
    }

    @Test
    public void testFoundCellsAreHighlighted() {
        model.setFound(0x1F, 2);

        assertEquals(Set.of(Style.MONOSPACE), model.getStyle(1, 15));
        assertEquals(Set.of(Style.MONOSPACE, Style.HIGHLIGHT), model.getStyle(1, 16));
        assertEquals(Set.of(Style.MONOSPACE, Style.HIGHLIGHT), model.getStyle(2, 1));
        assertEquals(Set.of(Style.MONOSPACE), model.getStyle(2, 2));

        model.setFound(0, 0);
        assertEquals(Set.of(Style.MONOSPACE), model.getStyle(1, 16));
    }

    @Test
    public void testMissingBankCannotBeShown() {
        assertThrows(IndexOutOfBoundsException.class, () -> model.setBank(2));
        assertEquals(0, model.getBank());
    }
}
