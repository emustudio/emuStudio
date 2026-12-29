/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.gui.MemorySearch.Mode;
import org.junit.Test;

import java.nio.ByteOrder;

import static org.junit.Assert.*;

public class MemorySearchTest {
    private final MemoryContextImpl memory = new MemoryContextImpl(2, 0x8000);

    private static byte[] parse(String text, Mode mode) {
        return MemorySearch.parse(text, mode, ByteOrder.LITTLE_ENDIAN);
    }

    private int find(int bank, byte[] sequence, int from, boolean forward) {
        return MemorySearch.find(memory, bank, sequence, from, forward).map(match -> match.address).orElse(-1);
    }

    @Test
    public void testBytesAreSeparatedBySpacesOrCommas() {
        assertArrayEquals(new byte[]{0x3E, 0x0A, 10, (byte) 0xFF}, parse(" 3E 0a, 10d,0xFF ", Mode.BYTES));
    }

    @Test
    public void testTextIsCharacters() {
        assertArrayEquals(new byte[]{'H', 'i', ' ', '!'}, parse("Hi !", Mode.TEXT));
    }

    @Test
    public void testInvalidSequenceIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> parse(" ", Mode.BYTES));
        assertThrows(IllegalArgumentException.class, () -> parse("3E 0x100", Mode.BYTES));
        assertThrows(IllegalArgumentException.class, () -> parse("", Mode.TEXT));
        assertThrows(IllegalArgumentException.class, () -> parse("\u20AC", Mode.TEXT));
    }

    @Test
    public void testNumbersHaveSizeAndByteOrder() {
        assertArrayEquals(new byte[]{0x34, 0x12}, parse("0x1234", Mode.INT16));
        assertArrayEquals(new byte[]{0x34, 0x12, 0, 0}, parse(" 1234h ", Mode.INT32));
        assertArrayEquals(new byte[]{(byte) 0xFE, -1, -1, -1, -1, -1, -1, -1}, parse("-2", Mode.INT64));
        assertArrayEquals(new byte[]{0, 0, (byte) 0xC0, 0x3F}, parse("1.5", Mode.FLOAT32));
        assertArrayEquals(new byte[]{0, 0, 0, 0, 0, 0, (byte) 0xF8, 0x3F}, parse("15e-1", Mode.FLOAT64));

        assertArrayEquals(new byte[]{0x12, 0x34}, MemorySearch.parse("0x1234", Mode.INT16, ByteOrder.BIG_ENDIAN));
        assertArrayEquals(new byte[]{0, 0, 0x03, (byte) 0xE8}, MemorySearch.parse("1000", Mode.INT32, ByteOrder.BIG_ENDIAN));
        assertArrayEquals(new byte[]{0, 0, 0, 0, 0, 0, 0, 5}, MemorySearch.parse("101b", Mode.INT64, ByteOrder.BIG_ENDIAN));
        assertArrayEquals(new byte[]{0x41, (byte) 0x80, 0, 0}, MemorySearch.parse("0x10", Mode.FLOAT32, ByteOrder.BIG_ENDIAN));
        assertArrayEquals(new byte[]{0x40, 0x1C, 0, 0, 0, 0, 0, 0}, MemorySearch.parse("7o", Mode.FLOAT64, ByteOrder.BIG_ENDIAN));
    }

    @Test
    public void testSignedAndUnsignedNumbersFit() {
        assertArrayEquals(new byte[]{0, (byte) 0x80}, parse("-32768", Mode.INT16));
        assertArrayEquals(new byte[]{-1, -1}, parse("65535", Mode.INT16));
        assertArrayEquals(new byte[]{-1, -1, -1, -1}, parse("4294967295d", Mode.INT32));
        assertArrayEquals(new byte[]{-1, -1, -1, -1, -1, -1, -1, -1}, parse("18446744073709551615", Mode.INT64));
        assertArrayEquals(new byte[]{-1, -1, -1, -1, -1, -1, -1, -1}, parse("0xFFFFFFFFFFFFFFFF", Mode.INT64));
        assertArrayEquals(new byte[]{0, 0, (byte) 0x80, 0x5F}, parse("0xFFFFFFFFFFFFFFFF", Mode.FLOAT32));
        assertArrayEquals(new byte[]{0, 0, (byte) 0x80, 0x7F}, parse("Infinity", Mode.FLOAT32));
    }

    @Test
    public void testNumbersOutOfRangeAreRejected() {
        assertRejected("65536", Mode.INT16, "does not fit in 16 bits");
        assertRejected("-32769", Mode.INT16, "does not fit in 16 bits");
        assertRejected("0xFFFFFFFFFFFFFFFF", Mode.INT32, "does not fit in 32 bits");
        assertRejected("18446744073709551616", Mode.INT64, "does not fit in 64 bits");
        assertRejected("1e39", Mode.FLOAT32, "does not fit in 32 bits");
        assertRejected("1e309", Mode.FLOAT64, "does not fit in 64 bits");
        assertRejected("1.5", Mode.INT16, "is not an integer");
        assertRejected("0x10000000000000000", Mode.INT64, "is not an integer up to 64 bits");
        assertRejected("1,5", Mode.FLOAT32, "is not a number");
        assertRejected(" ", Mode.INT16, "Enter a number");
    }

    private static void assertRejected(String text, Mode mode, String reason) {
        IllegalArgumentException e = assertThrows(text, IllegalArgumentException.class, () -> parse(text, mode));
        assertTrue(e.getMessage(), e.getMessage().contains(reason));
    }

    @Test
    public void testMatchesAreCounted() {
        memory.write(0x100, (byte) 9);
        memory.write(0x200, (byte) 9);
        memory.write(0xFFFF, (byte) 9);

        assertMatch(2, true, 0x101);
        assertMatch(3, true, 0x201);
        assertMatch(1, true, 0x10000);
        assertMatch(2, false, 0xFFFE);
        assertMatch(3, false, 0xFF);
    }

    private void assertMatch(int number, boolean forward, int from) {
        MemorySearch.Match match = MemorySearch.find(memory, 0, new byte[]{9}, from, forward).orElseThrow();
        assertEquals(number, match.number);
        assertEquals(3, match.count);
    }

    @Test
    public void testFindForwardAndBackward() {
        memory.write(0x100, new Byte[]{1, 2, 3});
        memory.write(0x200, new Byte[]{1, 2, 3});
        byte[] sequence = {1, 2, 3};

        assertEquals(0x100, find(0, sequence, 0, true));
        assertEquals(0x100, find(0, sequence, 0x100, true));
        assertEquals(0x200, find(0, sequence, 0x101, true));
        assertEquals(0x100, find(0, sequence, 0x1FF, false));
        assertEquals(0x200, find(0, sequence, -1, false));
    }

    @Test
    public void testFindWrapsAround() {
        memory.write(0x100, new Byte[]{1, 2});
        byte[] sequence = {1, 2};

        assertEquals(0x100, find(0, sequence, 0x101, true));
        assertEquals(0x100, find(0, sequence, 0xFF, false));
    }

    @Test
    public void testSequenceAtEndOfMemoryIsFound() {
        memory.write(0xFFFE, new Byte[]{7, 8});

        assertEquals(0xFFFE, find(0, new byte[]{7, 8}, 0x8000, true));
    }

    @Test
    public void testMissingSequenceIsNotFound() {
        assertEquals(-1, find(0, new byte[]{1, 2}, 0, true));
        assertEquals(-1, find(0, new byte[0], 0, true));
    }

    @Test
    public void testFindSearchesBankAsCpuWouldSeeIt() {
        memory.writeBank(1, 0x10, (byte) 5);
        memory.writeBank(1, 0x9000, (byte) 6);
        memory.addMemoryListener((from, to) -> fail("The search must not change the memory"));

        assertEquals(-1, find(0, new byte[]{5}, 0, true));
        assertEquals(0x10, find(1, new byte[]{5}, 0, true));
        assertEquals(0x9000, find(0, new byte[]{6}, 0, true));
        assertEquals(0x9000, find(1, new byte[]{6}, 0, true));
        assertEquals(0, memory.getSelectedBank());
    }
}
