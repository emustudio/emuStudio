/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.memory.ssem.MemoryContextImpl;
import org.junit.Test;

import static net.emustudio.plugins.memory.ssem.gui.MemoryTableModel.*;
import static org.junit.Assert.*;

public class MemoryTableModelTest {
    private final MemoryContextImpl memory = new MemoryContextImpl();
    private final MemoryTableModel model = new MemoryTableModel(memory);

    @Test(expected = NullPointerException.class)
    public void testCreateInstanceWithNullMemoryThrows() {
        new MemoryTableModel(null);
    }

    @Test
    public void testEditableAreOnlyValueColumns() {
        assertTrue(model.getCell(0, COLUMN_HEX).isEditable());
        assertTrue(model.getCell(0, COLUMN_DEC).isEditable());
        assertTrue(model.getCell(0, COLUMN_CHAR).isEditable());
        assertFalse(model.getCell(0, COLUMN_LINE).isEditable());
        for (int i = 0; i < 32; i++) {
            assertFalse(model.getCell(0, COLUMN_FIRST_BIT + i).isEditable());
        }
    }

    @Test
    public void testBitsAreShownFromTheFirstBitOfTheLine() {
        memory.write(4, new Byte[]{0x68, 0x06, 0, 0}); // STO 22

        StringBuilder bits = new StringBuilder();
        for (int i = 0; i < 32; i++) {
            bits.append(model.getCell(1, COLUMN_FIRST_BIT + i).getText().equals(BIT_SET) ? '1' : '0');
        }
        assertEquals("01101000000001100000000000000000", bits.toString());
        assertEquals("01", model.getCell(1, COLUMN_LINE).getText());
        assertTrue(model.getCell(1, COLUMN_FIRST_BIT + 1).getStyle().contains(Style.HIGHLIGHT));
        assertTrue(model.getCell(1, COLUMN_FIRST_BIT).getStyle().contains(Style.MUTED));
    }

    @Test
    public void testValuesOfTheWord() {
        memory.writeWord(2, -3);

        assertEquals("0xFFFFFFFD", model.getCell(2, COLUMN_HEX).getText());
        assertEquals("-3", model.getCell(2, COLUMN_DEC).getText());
    }

    @Test
    public void testCharactersOfTheWord() {
        memory.writeWord(2, 0x41420043);

        assertEquals("AB.C", model.getCell(2, COLUMN_CHAR).getText());
    }

    @Test
    public void testToggleBitWritesTheBit() {
        model.toggleBit(10, COLUMN_FIRST_BIT + 16);
        assertArrayEquals(new Byte[]{0, 0, (byte) 0x80, 0}, memory.read(40, 4));

        model.toggleBit(10, COLUMN_FIRST_BIT + 16);
        assertEquals(0, memory.peekWord(10));
    }

    @Test
    public void testToggleOutsideOfBitsDoesNothing() {
        model.toggleBit(10, COLUMN_LINE);
        model.toggleBit(10, COLUMN_HEX);
        assertEquals(0, memory.peekWord(10));
    }

    @Test
    public void testSetHexValue() {
        model.edit(10, COLUMN_HEX, "0xFF");
        assertArrayEquals(new Byte[]{(byte) 0xFF, 0, 0, 0}, memory.read(40, 4));

        model.edit(10, COLUMN_HEX, "0xFFFFFFFF");
        assertEquals(-1, memory.peekWord(10));
    }

    @Test
    public void testSetDecValue() {
        model.edit(10, COLUMN_DEC, "-2");
        assertEquals(-2, memory.peekWord(10));
    }

    @Test(expected = NumberFormatException.class)
    public void testSetTooBigValueThrows() {
        model.edit(10, COLUMN_HEX, "0x100000000");
    }

    @Test(expected = NumberFormatException.class)
    public void testSetInvalidNumberThrows() {
        model.edit(10, COLUMN_DEC, "abc");
    }

    @Test
    public void testSetCharValue() {
        model.edit(10, COLUMN_CHAR, "AB");
        assertEquals(0x41420000, memory.peekWord(10));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSetTooManyCharsThrows() {
        model.edit(10, COLUMN_CHAR, "ABCDE");
    }
}
