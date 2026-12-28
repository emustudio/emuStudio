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

import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.gui.MemorySearch.Mode;
import org.junit.Test;

import static org.junit.Assert.*;

public class MemorySearchTest {
    private final MemoryContextImpl memory = new MemoryContextImpl(2, 0x8000);

    @Test
    public void testBytesAreSeparatedBySpacesOrCommas() {
        assertArrayEquals(new byte[]{0x3E, 0x0A, 10, (byte) 0xFF}, MemorySearch.parse(" 3E 0a, 10d,0xFF ", Mode.BYTES));
    }

    @Test
    public void testTextIsCharacters() {
        assertArrayEquals(new byte[]{'H', 'i', ' ', '!'}, MemorySearch.parse("Hi !", Mode.TEXT));
    }

    @Test
    public void testInvalidSequenceIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> MemorySearch.parse(" ", Mode.BYTES));
        assertThrows(IllegalArgumentException.class, () -> MemorySearch.parse("3E 0x100", Mode.BYTES));
        assertThrows(IllegalArgumentException.class, () -> MemorySearch.parse("", Mode.TEXT));
        assertThrows(IllegalArgumentException.class, () -> MemorySearch.parse("\u20AC", Mode.TEXT));
    }

    @Test
    public void testFindForwardAndBackward() {
        memory.write(0x100, new Byte[]{1, 2, 3});
        memory.write(0x200, new Byte[]{1, 2, 3});
        byte[] sequence = {1, 2, 3};

        assertEquals(0x100, MemorySearch.find(memory, 0, sequence, 0, true));
        assertEquals(0x100, MemorySearch.find(memory, 0, sequence, 0x100, true));
        assertEquals(0x200, MemorySearch.find(memory, 0, sequence, 0x101, true));
        assertEquals(0x100, MemorySearch.find(memory, 0, sequence, 0x1FF, false));
        assertEquals(0x200, MemorySearch.find(memory, 0, sequence, -1, false));
    }

    @Test
    public void testFindWrapsAround() {
        memory.write(0x100, new Byte[]{1, 2});
        byte[] sequence = {1, 2};

        assertEquals(0x100, MemorySearch.find(memory, 0, sequence, 0x101, true));
        assertEquals(0x100, MemorySearch.find(memory, 0, sequence, 0xFF, false));
    }

    @Test
    public void testSequenceAtEndOfMemoryIsFound() {
        memory.write(0xFFFE, new Byte[]{7, 8});

        assertEquals(0xFFFE, MemorySearch.find(memory, 0, new byte[]{7, 8}, 0x8000, true));
    }

    @Test
    public void testMissingSequenceIsNotFound() {
        assertEquals(-1, MemorySearch.find(memory, 0, new byte[]{1, 2}, 0, true));
        assertEquals(-1, MemorySearch.find(memory, 0, new byte[0], 0, true));
    }

    @Test
    public void testFindSearchesBankAsCpuWouldSeeIt() {
        memory.writeBank(1, 0x10, (byte) 5);
        memory.writeBank(1, 0x9000, (byte) 6);
        memory.addMemoryListener((from, to) -> fail("The search must not change the memory"));

        assertEquals(-1, MemorySearch.find(memory, 0, new byte[]{5}, 0, true));
        assertEquals(0x10, MemorySearch.find(memory, 1, new byte[]{5}, 0, true));
        assertEquals(0x9000, MemorySearch.find(memory, 0, new byte[]{6}, 0, true));
        assertEquals(0x9000, MemorySearch.find(memory, 1, new byte[]{6}, 0, true));
        assertEquals(0, memory.getSelectedBank());
    }
}
