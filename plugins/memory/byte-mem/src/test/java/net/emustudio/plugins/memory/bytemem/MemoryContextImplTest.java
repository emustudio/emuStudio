/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class MemoryContextImplTest {
    private final List<String> changes = new ArrayList<>();

    private MemoryContextImpl createMemory(int banks, int boundary) {
        MemoryContextImpl memory = new MemoryContextImpl(banks, boundary);
        memory.addMemoryListener((from, to) -> changes.add(Integer.toHexString(from) + "-" + Integer.toHexString(to)));
        return memory;
    }

    @Test
    public void testWriteIsReadAndReported() {
        MemoryContextImpl memory = createMemory(1, 0);

        memory.write(0xFFFF, (byte) 0x3E);

        assertEquals(0x3E, (byte) memory.read(0xFFFF));
        assertEquals(List.of("ffff-ffff"), changes);
    }

    @Test
    public void testAddressesOutOfMemoryThrow() {
        // 1001 is not a multiple of 64 (a word of the ROM map); no cells, all but the last one, or all are banked
        for (int boundary : new int[]{0, 1000, 1001}) {
            MemoryContextImpl memory = new MemoryContextImpl(1001, 2, boundary);
            memory.addMemoryListener((from, to) -> changes.add(from + "-" + to));

            for (int address : new int[]{-1, 1001, 0xFFFF}) {
                assertThrows(IndexOutOfBoundsException.class, () -> memory.read(address));
                assertThrows(IndexOutOfBoundsException.class, () -> memory.peek(address));
                assertThrows(IndexOutOfBoundsException.class, () -> memory.write(address, (byte) 1));
            }
            assertThrows(IndexOutOfBoundsException.class, () -> memory.read(1000, 2));
            assertThrows(IndexOutOfBoundsException.class, () -> memory.write(1000, new Byte[]{1, 2}));
            assertEquals(0, (byte) memory.read(1000));
            assertTrue(changes.isEmpty());
        }
    }

    @Test
    public void testBanksAreSeparateBelowTheCommonBoundary() {
        MemoryContextImpl memory = createMemory(4, 0xC000);

        memory.write(0x1000, (byte) 1);
        memory.selectBank(2);
        assertEquals(0, (byte) memory.read(0x1000));
        memory.write(0x1000, (byte) 2);
        memory.write(0xBFFF, new Byte[]{3, 4});

        assertEquals(2, memory.getSelectedBank());
        assertArrayEquals(new Byte[]{2}, memory.read(0x1000, 1));
        assertEquals(1, memory.peekBank(0, 0x1000));
        assertEquals(2, memory.peekBank(2, 0x1000));
        assertEquals(0, memory.peekBank(1, 0x1000));
        assertEquals(0, memory.peekBank(0, 0xBFFF));
        assertEquals(3, memory.peekBank(2, 0xBFFF));
        assertEquals(4, memory.peekBank(0, 0xC000));
        memory.selectBank(0);
        assertEquals(1, (byte) memory.read(0x1000));
    }

    @Test
    public void testAddressesFromTheCommonBoundaryAreSharedByAllBanks() {
        MemoryContextImpl memory = createMemory(4, 0xC000);
        memory.selectBank(3);

        memory.write(0xC000, (byte) 5);

        for (int bank = 0; bank < 4; bank++) {
            assertEquals(5, memory.peekBank(bank, 0xC000));
        }
        assertEquals(5, memory.getRawBank(0)[0xC000]);
        assertEquals(0xC000, memory.getRawBank(3).length);
    }

    @Test
    public void testSelectingAnotherBankReportsBankedAddresses() {
        MemoryContextImpl memory = createMemory(2, 0x8000);

        memory.selectBank(0);
        memory.selectBank(1);

        assertEquals(List.of("0-7fff"), changes);
    }

    @Test
    public void testSelectingBankWithoutBankedAddressesReportsNothing() {
        MemoryContextImpl memory = createMemory(2, 0);

        memory.selectBank(1);

        assertEquals(1, memory.getSelectedBank());
        assertTrue(changes.isEmpty());
    }

    @Test
    public void testSelectingMissingBankThrows() {
        MemoryContextImpl memory = createMemory(2, 0x8000);

        assertThrows(IndexOutOfBoundsException.class, () -> memory.selectBank(2));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.selectBank(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.peekBank(2, 0));
        assertEquals(0, memory.getSelectedBank());
    }

    @Test
    public void testInvalidGeometryIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new MemoryContextImpl(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new MemoryContextImpl(257, 0));
        assertThrows(IllegalArgumentException.class, () -> new MemoryContextImpl(2, -1));
        assertThrows(IllegalArgumentException.class, () -> new MemoryContextImpl(2, 0x10001));
    }

    @Test
    public void testWholeMemoryCanBeBanked() {
        MemoryContextImpl memory = createMemory(2, 0x10000);
        memory.selectBank(1);

        memory.write(0xFFFF, (byte) 7);

        assertEquals(0, memory.peekBank(0, 0xFFFF));
        assertEquals(7, (byte) memory.read(0xFFFF));
    }

    @Test
    public void testWriteToRomDoesNothingAndIsNotReported() {
        MemoryContextImpl memory = createMemory(1, 0);
        memory.writeImage(0, 0xF800, new byte[]{0x31});
        memory.setReadOnly(new AddressRange(0xF800, 0xFFFF), true);
        changes.clear();

        memory.write(0xF800, (byte) 0);
        memory.write(0xFFFF, new Byte[]{1});
        memory.writeBank(0, 0xF801, (byte) 1);

        assertEquals(0x31, (byte) memory.read(0xF800));
        assertEquals(0, (byte) memory.read(0xFFFF));
        assertEquals(0, (byte) memory.read(0xF801));
        assertTrue(changes.isEmpty());
        assertTrue(memory.isReadOnly(0xF800));
        assertFalse(memory.isReadOnly(0xF7FF));
    }

    @Test
    public void testArrayWriteSkipsRomAndReportsWrittenCells() {
        MemoryContextImpl memory = createMemory(1, 0);
        memory.setReadOnly(new AddressRange(0x102, 0x103), true);

        memory.write(0x100, new Byte[]{1, 2, 3, 4, 5, 6});

        assertArrayEquals(new Byte[]{1, 2, 0, 0, 5, 6}, memory.read(0x100, 6));
        assertEquals(List.of("100-101", "104-105"), changes);
    }

    @Test
    public void testRomIsTheSameInAllBanks() {
        MemoryContextImpl memory = createMemory(2, 0x8000);
        memory.setReadOnly(new AddressRange(0, 0xFF), true);
        memory.selectBank(1);

        memory.write(0x10, (byte) 1);
        memory.writeBank(0, 0x10, (byte) 1);

        assertEquals(0, memory.peekBank(0, 0x10));
        assertEquals(0, memory.peekBank(1, 0x10));
    }

    @Test
    public void testReadOnlyRangesAreJoinedAndSplit() {
        MemoryContextImpl memory = createMemory(1, 0);

        memory.setReadOnly(new AddressRange(0x20, 0x2F), true);
        memory.setReadOnly(new AddressRange(0x10, 0x1F), true);
        memory.setReadOnly(new AddressRange(0xFFFF, 0xFFFF), true);
        assertEquals(List.of(new AddressRange(0x10, 0x2F), new AddressRange(0xFFFF, 0xFFFF)),
                memory.getReadOnlyRanges());

        memory.setReadOnly(new AddressRange(0x18, 0x18), false);
        assertEquals(List.of(new AddressRange(0x10, 0x17), new AddressRange(0x19, 0x2F),
                new AddressRange(0xFFFF, 0xFFFF)), memory.getReadOnlyRanges());
        assertThrows(IndexOutOfBoundsException.class,
                () -> memory.setReadOnly(new AddressRange(0xFFFF, 0x10000), true));
    }

    @Test
    public void testImageOverwritesRomInGivenBank() {
        MemoryContextImpl memory = createMemory(2, 0x8000);
        memory.setReadOnly(new AddressRange(0x7FFF, 0x8000), true);

        memory.writeImage(1, 0x7FFE, new byte[]{1, 2, 3, 4});

        assertEquals(0, memory.getSelectedBank());
        assertEquals(0, memory.peekBank(0, 0x7FFF));
        assertEquals(2, memory.peekBank(1, 0x7FFF));
        assertEquals(3, memory.peekBank(0, 0x8000));
        assertEquals(4, memory.peekBank(1, 0x8001));
        assertEquals(List.of("7ffe-8001"), changes);
    }

    @Test
    public void testImageInCommonAddressesOfOtherBankIsWritten() {
        MemoryContextImpl memory = createMemory(2, 0x8000);

        memory.writeImage(1, 0x9000, new byte[]{9});

        assertEquals(9, memory.peekBank(0, 0x9000));
    }

    @Test
    public void testPeekHasNoSideEffects() {
        MemoryContextImpl memory = createMemory(2, 0x8000);
        memory.write(0x10, (byte) 1);
        changes.clear();

        assertEquals(1, (byte) memory.peek(0x10));
        assertEquals(0, memory.peekBank(1, 0x10));
        assertEquals(0, memory.getSelectedBank());
        assertTrue(changes.isEmpty());
    }

    @Test
    public void testEraseKeepsRom() {
        MemoryContextImpl memory = createMemory(2, 0x8000);
        memory.writeImage(1, 0, new byte[]{1, 2});
        memory.writeImage(0, 0xFFFE, new byte[]{3, 4});
        memory.setReadOnly(new AddressRange(0xFFFF, 0xFFFF), true);
        memory.setReadOnly(new AddressRange(1, 1), true);
        changes.clear();

        memory.clear();

        assertEquals(0, memory.peekBank(1, 0));
        assertEquals(2, memory.peekBank(1, 1));
        assertEquals(0, memory.peekBank(0, 0xFFFE));
        assertEquals(4, memory.peekBank(0, 0xFFFF));
        assertEquals(List.of("0-ffff"), changes);
    }

    @Test
    public void testRawWritesAreReportedOnRequest() {
        MemoryContextImpl memory = createMemory(1, 0);

        memory.getRawBank(0)[0x20] = 7;
        assertTrue(changes.isEmpty());
        memory.notifyRawChange(0x20, 0x20);

        assertEquals(7, (byte) memory.read(0x20));
        assertEquals(List.of("20-20"), changes);
        assertThrows(IndexOutOfBoundsException.class, () -> memory.notifyRawChange(0, 0x10000));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.getRawBank(1));
    }

    @Test
    public void testMemoryCanHaveOneMegabyte() {
        MemoryContextImpl memory = new MemoryContextImpl(0x100000, 1, 0);
        memory.write(0xFFFFF, (byte) 7);
        memory.setReadOnly(new AddressRange(0xF0000, 0xFFFFF), true);
        memory.write(0xFFFFF, (byte) 8);

        assertEquals(0x100000, memory.getSize());
        assertEquals(7, (byte) memory.read(0xFFFFF));
        assertEquals(List.of(new AddressRange(0xF0000, 0xFFFFF)), memory.getReadOnlyRanges());
    }

    @Test
    public void testRomAndImagesMustBeInMemory() {
        MemoryContextImpl memory = new MemoryContextImpl(1001, 1, 0);

        memory.setReadOnly(new AddressRange(1000, 1000), true);
        memory.writeImage(0, 999, new byte[]{1, 2});

        assertEquals(2, (byte) memory.read(1000));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.setReadOnly(new AddressRange(1000, 1001), true));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.writeImage(0, 1000, new byte[]{1, 2}));
        assertEquals(2, (byte) memory.read(1000));
    }

    @Test
    public void testAddressesHaveDigitsOfCpu() {
        assertEquals("0x03E8", new MemoryContextImpl(1001, 1, 0).formatAddress(1000));
        assertEquals("0x003E8", new MemoryContextImpl(0x10001, 1, 0).formatAddress(1000));
        assertEquals("0x0003E8", new MemoryContextImpl(0x100001, 1, 0).formatAddress(1000));
    }
}
