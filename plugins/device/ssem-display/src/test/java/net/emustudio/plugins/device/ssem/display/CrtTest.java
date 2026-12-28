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
package net.emustudio.plugins.device.ssem.display;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public class CrtTest {
    private MemoryStub memory;
    private Crt crt;
    private ScreenStub screen;

    @Before
    public void setUp() {
        memory = new MemoryStub();
        crt = new Crt(memory);
        memory.addMemoryListener(crt::memoryChanged);
        screen = new ScreenStub(Crt.COLUMNS, Crt.ROWS);
    }

    @Test
    public void testBitZeroIsTheLeftmostDot() {
        memory.writeLine(3, 0b101);

        assertTrue(crt.isOn(3, 0));
        assertFalse(crt.isOn(3, 1));
        assertTrue(crt.isOn(3, 2));
        assertFalse(crt.isOn(2, 0));
    }

    @Test
    public void testCharacterShowsEvenLineAboveOddLine() {
        memory.writeLine(0, 0b01);
        memory.writeLine(1, 0b10);
        crt.attach(screen);

        assertFalse(screen.cursorVisible);
        assertEquals(Crt.COLUMNS * Crt.ROWS, screen.puts);
        assertEquals(Crt.UPPER_HALF, screen.characters[0][0]);
        assertEquals(Crt.COLOR_ON, screen.attributes[0][0].getForeground());
        assertEquals(Crt.COLOR_OFF, screen.attributes[0][0].getBackground());
        assertEquals(Crt.COLOR_OFF, screen.attributes[0][1].getForeground());
        assertEquals(Crt.COLOR_ON, screen.attributes[0][1].getBackground());
        assertEquals(Crt.COLOR_OFF, screen.attributes[0][2].getForeground());
        assertEquals(Crt.COLOR_OFF, screen.attributes[0][2].getBackground());
    }

    @Test
    public void testMemoryChangeRedrawsOnlyItsRow() {
        crt.attach(screen);
        screen.puts = 0;

        memory.writeLine(31, 1 << 31);

        assertEquals(Crt.COLUMNS, screen.puts);
        assertEquals(Crt.COLOR_ON, screen.attributes[15][31].getBackground());
        assertEquals(Crt.COLOR_OFF, screen.attributes[15][31].getForeground());
    }

    @Test
    public void testNothingIsDrawnWithoutScreen() {
        memory.writeLine(0, -1);
        crt.redraw();

        assertEquals(0, screen.puts);
    }

    @Test
    public void testTextHasLineNumbersAndDots() {
        memory.writeLine(0, 0b11);
        memory.writeLine(31, 1 << 31);

        String[] lines = crt.toText().split("\n");

        assertEquals(32, lines.length);
        assertEquals("00 ##..............................", lines[0]);
        assertEquals("01 ................................", lines[1]);
        assertEquals("31 ...............................#", lines[31]);
    }
}
