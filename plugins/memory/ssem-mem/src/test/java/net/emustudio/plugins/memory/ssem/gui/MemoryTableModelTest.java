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
        assertTrue(model.isEditable(0, COLUMN_HEX));
        assertTrue(model.isEditable(0, COLUMN_DEC));
        assertTrue(model.isEditable(0, COLUMN_CHAR));
        assertFalse(model.isEditable(0, COLUMN_LINE));
        for (int i = 0; i < 32; i++) {
            assertFalse(model.isEditable(0, COLUMN_FIRST_BIT + i));
        }
    }

    @Test
    public void testBitsAreShownFromTheFirstBitOfTheLine() {
        memory.write(4, new Byte[]{0x68, 0x06, 0, 0}); // STO 22

        StringBuilder bits = new StringBuilder();
        for (int i = 0; i < 32; i++) {
            bits.append(model.getText(1, COLUMN_FIRST_BIT + i).equals(BIT_SET) ? '1' : '0');
        }
        assertEquals("01101000000001100000000000000000", bits.toString());
        assertEquals("01", model.getText(1, COLUMN_LINE));
        assertTrue(model.getStyle(1, COLUMN_FIRST_BIT + 1).contains(Style.HIGHLIGHT));
        assertTrue(model.getStyle(1, COLUMN_FIRST_BIT).contains(Style.MUTED));
    }

    @Test
    public void testValuesOfTheWord() {
        memory.writeWord(2, -3);

        assertEquals("0xFFFFFFFD", model.getText(2, COLUMN_HEX));
        assertEquals("-3", model.getText(2, COLUMN_DEC));
    }

    @Test
    public void testCharactersOfTheWord() {
        memory.writeWord(2, 0x41420043);

        assertEquals("AB.C", model.getText(2, COLUMN_CHAR));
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
        model.setText(10, COLUMN_HEX, "0xFF");
        assertArrayEquals(new Byte[]{(byte) 0xFF, 0, 0, 0}, memory.read(40, 4));

        model.setText(10, COLUMN_HEX, "0xFFFFFFFF");
        assertEquals(-1, memory.peekWord(10));
    }

    @Test
    public void testSetDecValue() {
        model.setText(10, COLUMN_DEC, "-2");
        assertEquals(-2, memory.peekWord(10));
    }

    @Test(expected = NumberFormatException.class)
    public void testSetTooBigValueThrows() {
        model.setText(10, COLUMN_HEX, "0x100000000");
    }

    @Test(expected = NumberFormatException.class)
    public void testSetInvalidNumberThrows() {
        model.setText(10, COLUMN_DEC, "abc");
    }

    @Test
    public void testSetCharValue() {
        model.setText(10, COLUMN_CHAR, "AB");
        assertEquals(0x41420000, memory.peekWord(10));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSetTooManyCharsThrows() {
        model.setText(10, COLUMN_CHAR, "ABCDE");
    }
}
