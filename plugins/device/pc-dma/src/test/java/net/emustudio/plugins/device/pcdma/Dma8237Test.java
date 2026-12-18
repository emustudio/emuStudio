/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import org.easymock.Capture;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class Dma8237Test {
    private static final int SINGLE = 0x40, BLOCK = 0x80;
    private static final int VERIFY = 0x00, WRITE = 0x04, READ = 0x08;
    private static final int AUTO_INITIALIZE = 0x10, DECREMENT = 0x20;

    private final Dma8237 dma = new Dma8237();
    private final List<Integer> completions = new ArrayList<>();
    private final List<Boolean> terminalCounts = new ArrayList<>();
    private final DmaContext.Completion device = new DmaContext.Completion() {
        @Override
        public String getName() {
            return "Test DMA device";
        }

        @Override
        public void transferCompleted(int bytes, boolean terminalCount) {
            completions.add(bytes);
            terminalCounts.add(terminalCount);
        }
    };

    @SuppressWarnings("unchecked")
    private static MemoryContext<Byte> memory() {
        return createStrictMock(MemoryContext.class);
    }

    @Test
    public void singleTransfersUseFiveGrantedClocksPerByteAndReturnTheBus() {
        program(2, 0x7c00, 1, SINGLE | WRITE);
        dma.setPage(2, 1);
        MemoryContext<Byte> memory = memory();
        Capture<Byte> first = newCapture();
        Capture<Byte> second = newCapture();
        memory.write(eq(0x17c00), capture(first));
        memory.write(eq(0x17c01), capture(second));
        replay(memory);

        assertTrue(dma.transfer(2, memory, new byte[]{0x12, 0x34}, true, device));
        grant(4);

        assertTrue(dma.isBusRequested());
        assertFalse("Memory must not be written before the fifth granted clock", first.hasCaptured());
        assertTrue(completions.isEmpty());

        grant(1);

        assertEquals(Byte.valueOf((byte) 0x12), first.getValue());
        assertFalse(second.hasCaptured());
        assertFalse("Single mode returns the bus after the first byte", dma.isBusRequested());

        dma.releaseBus();
        assertTrue(dma.isBusRequested());
        grant(5);

        assertEquals(Byte.valueOf((byte) 0x34), second.getValue());
        assertEquals(List.of(2), completions);
        assertEquals("Channel 2 terminal count", 4, dma.readData(8).intValue());
        verify(memory);
    }

    @Test
    public void refreshReachesTerminalCountAfterFourGrantedClocks() {
        program(0, 0, 0, SINGLE | READ | AUTO_INITIALIZE);

        dma.refresh(1);
        grant(3);

        assertEquals("Only the refresh request is visible before the fourth clock", 0x10, dma.readData(8).intValue());
        assertTrue(dma.isBusRequested());

        grant(1);

        assertEquals("Channel 0 terminal count", 1, dma.readData(8).intValue());
        assertFalse(dma.isBusRequested());
    }

    @Test
    public void blockTransferKeepsTheBusUntilTheLastByte() {
        program(3, 0x0100, 2, BLOCK | READ);
        dma.setPage(3, 2);
        MemoryContext<Byte> memory = memory();
        expect(memory.read(0x20100)).andReturn((byte) 0x0a);
        expect(memory.read(0x20101)).andReturn((byte) 0x0b);
        expect(memory.read(0x20102)).andReturn((byte) 0x0c);
        replay(memory);
        byte[] buffer = new byte[3];

        assertTrue(dma.transfer(3, memory, buffer, false, device));
        grant(10);

        assertTrue("Block mode keeps the bus between bytes", dma.isBusRequested());
        assertTrue(completions.isEmpty());

        grant(5);

        assertArrayEquals(new byte[]{0x0a, 0x0b, 0x0c}, buffer);
        assertEquals(List.of(3), completions);
        assertFalse(dma.isBusRequested());
        assertFalse("Terminal count masks a channel without auto-initialize", dma.isEnabled(3));
        assertEquals(8, dma.readData(8).intValue());
        verify(memory);
    }

    @Test
    public void terminalCountEndsTransferBeforeTheBufferIsFull() {
        program(1, 0x0040, 0, BLOCK | WRITE);
        MemoryContext<Byte> memory = memory();
        memory.write(0x0040, (byte) 1);
        replay(memory);

        assertTrue(dma.transfer(1, memory, new byte[]{1, 2, 3}, true, device));
        grant(5);

        assertEquals(List.of(1), completions);
        assertEquals(List.of(true), terminalCounts);
        assertFalse(dma.isBusRequested());
        assertEquals(2, dma.readData(8).intValue());
        verify(memory);
    }

    @Test
    public void bufferEndingBeforeTerminalCountIsReportedWithoutTerminalCount() {
        program(1, 0x0040, 2, BLOCK | WRITE);
        MemoryContext<Byte> memory = memory();
        memory.write(0x0040, (byte) 1);
        memory.write(0x0041, (byte) 2);
        replay(memory);

        assertTrue(dma.transfer(1, memory, new byte[]{1, 2}, true, device));
        grant(10);

        assertEquals(List.of(2), completions);
        assertEquals(List.of(false), terminalCounts);
        assertEquals("No terminal count in the status register", 0, dma.readData(8).intValue());
        verify(memory);
    }

    @Test
    public void autoInitializeReloadsAddressAndCountAndKeepsTheChannelUnmasked() {
        program(2, 0x1000, 0, SINGLE | WRITE | AUTO_INITIALIZE);
        MemoryContext<Byte> memory = memory();
        memory.write(0x1000, (byte) 7);
        replay(memory);

        assertTrue(dma.transfer(2, memory, new byte[]{7, 8}, true, device));
        grant(5);

        Dma8237.ChannelStatus status = dma.snapshot()[2];
        assertEquals(List.of(1), completions);
        assertEquals(0x1000, status.address);
        assertEquals(0, status.count);
        assertFalse(status.masked);
        assertTrue(status.terminalCount);
        assertTrue(dma.isEnabled(2));
        verify(memory);
    }

    @Test
    public void decrementModeMovesTheAddressDown() {
        program(1, 0x0010, 1, BLOCK | WRITE | DECREMENT);
        MemoryContext<Byte> memory = memory();
        memory.write(0x0010, (byte) 1);
        memory.write(0x000f, (byte) 2);
        replay(memory);

        assertTrue(dma.transfer(1, memory, new byte[]{1, 2}, true, device));
        grant(10);

        Dma8237.ChannelStatus status = dma.snapshot()[1];
        assertEquals(List.of(2), completions);
        assertEquals(0x000e, status.address);
        assertEquals(0xffff, status.count);
        assertTrue(status.masked);
        verify(memory);
    }

    @Test
    public void verifyTransfersCountBytesWithoutTouchingMemory() {
        program(2, 0x2000, 1, BLOCK | VERIFY);
        MemoryContext<Byte> memory = memory();
        replay(memory);

        assertTrue(dma.transfer(2, memory, new byte[2], true, device));
        grant(10);

        assertEquals(List.of(2), completions);
        assertEquals(0x2002, dma.snapshot()[2].address);
        verify(memory);
    }

    @Test
    public void rejectsTransfersThatDoNotMatchTheChannel() {
        program(2, 0, 0xff, SINGLE | WRITE);
        program(1, 0, 0xff, SINGLE | 0x0c);
        MemoryContext<Byte> memory = memory();

        assertFalse("Direction must match the mode", dma.transfer(2, memory, new byte[1], false, device));
        assertFalse("Empty buffers are rejected", dma.transfer(2, memory, new byte[0], true, device));
        assertTrue(dma.transfer(2, memory, new byte[1], true, device));
        assertFalse("A channel holds one request", dma.transfer(2, memory, new byte[1], true, device));
        assertFalse("Illegal transfer type", dma.transfer(1, memory, new byte[1], true, device));
        assertFalse("Illegal transfer type", dma.transfer(1, memory, new byte[1], false, device));
    }

    @Test
    public void cancelledTransferNeverCompletes() {
        program(2, 0, 0xff, SINGLE | WRITE);
        MemoryContext<Byte> memory = memory();
        replay(memory);

        assertTrue(dma.transfer(2, memory, new byte[1], true, device));
        grant(3);
        dma.cancelTransfer(2);
        grant(5);

        assertFalse(dma.isBusRequested());
        assertTrue(completions.isEmpty());
        assertTrue("The channel accepts a new request", dma.transfer(2, memory, new byte[1], true, device));
        verify(memory);
    }

    @Test
    public void fixedPriorityServesTheLowestChannelFirst() {
        MemoryContext<Byte> memory = memory();
        memory.write(0x0100, (byte) 1);
        memory.write(0x0101, (byte) 2);
        memory.write(0x0300, (byte) 3);
        replay(memory);

        serveChannelsOneAndThree(memory);

        assertEquals(List.of(2, 1), completions);
        verify(memory);
    }

    @Test
    public void rotatingPriorityServesTheNextChannelAfterEachGrant() {
        dma.writeData(8, 0x10);
        MemoryContext<Byte> memory = memory();
        memory.write(0x0100, (byte) 1);
        memory.write(0x0300, (byte) 3);
        memory.write(0x0101, (byte) 2);
        replay(memory);

        serveChannelsOneAndThree(memory);

        assertEquals(List.of(1, 2), completions);
        verify(memory);
    }

    @Test
    public void controllerDisableAndMasksBlockDeviceRequests() {
        program(2, 0, 0xff, SINGLE | WRITE);
        assertTrue(dma.transfer(2, memory(), new byte[1], true, device));
        assertTrue(dma.isBusRequested());

        dma.writeData(8, 0x04);
        assertFalse(dma.isEnabled(2));
        assertFalse(dma.isBusRequested());

        dma.writeData(8, 0);
        dma.writeData(10, 0x04 | 2);
        assertFalse("Single mask bit", dma.isBusRequested());

        dma.writeData(14, 0);
        assertTrue("Clear all masks", dma.isBusRequested());

        dma.writeData(15, 0x04);
        assertFalse("Write all masks", dma.isBusRequested());
        assertTrue(dma.isEnabled(1));

        dma.writeData(14, 0);
        dma.writeData(13, 0);
        for (int channel = 0; channel < 4; channel++) {
            assertFalse("Master clear masks every channel", dma.isEnabled(channel));
        }
        dma.writeData(10, 2);
        assertTrue("Master clear keeps the device request", dma.isBusRequested());
    }

    @Test
    public void addressAndCountRegistersUseTheBytePointer() {
        dma.writeData(0, 0x34);
        dma.writeData(0, 0x12);
        dma.writeData(0, 0x78);
        dma.writeData(12, 0);
        dma.writeData(0, 0x56);
        dma.writeData(12, 0);

        assertEquals(0x56, dma.readData(0).intValue());
        assertEquals(0x12, dma.readData(0).intValue());

        dma.writeData(7, 0xcd);
        dma.writeData(7, 0xab);
        assertEquals(0xcd, dma.readData(7).intValue());
        assertEquals(0xab, dma.readData(7).intValue());
        assertEquals(0xabcd, dma.snapshot()[3].count);
        assertEquals("Only the status register is readable above port 7", 0xff, dma.readData(9).intValue());
    }

    @Test
    public void statusReportsRequestsAndClearsTerminalCountButSnapshotDoesNot() {
        dma.writeData(10, 1);
        dma.writeData(9, 0x04 | 1);
        assertEquals("Software request", 0x20, dma.readData(8).intValue());
        assertFalse("Software requests do not take the bus", dma.isBusRequested());
        dma.writeData(9, 1);

        program(2, 0, 0, SINGLE | WRITE);
        MemoryContext<Byte> memory = memory();
        memory.write(0, (byte) 0);
        replay(memory);
        assertTrue(dma.transfer(2, memory, new byte[1], true, device));
        assertEquals("Device request", 0x40, dma.readData(8).intValue());

        grant(5);

        assertTrue(dma.snapshot()[2].terminalCount);
        assertTrue(dma.snapshot()[2].terminalCount);
        assertEquals(0x04, dma.readData(8).intValue());
        assertEquals(0, dma.readData(8).intValue());
        assertFalse(dma.snapshot()[2].terminalCount);
        verify(memory);
    }

    @Test
    public void resetDropsRequestsAndRegisters() {
        dma.setPage(2, 0x1f);
        program(2, 0x1234, 0xff, SINGLE | WRITE);
        assertTrue(dma.transfer(2, memory(), new byte[1], true, device));

        dma.reset();

        Dma8237.ChannelStatus status = dma.snapshot()[2];
        assertFalse(dma.isBusRequested());
        assertEquals(0, status.page);
        assertEquals(0, status.address);
        assertTrue(status.masked);
        program(2, 0, 0xff, SINGLE | WRITE);
        assertTrue(dma.transfer(2, memory(), new byte[1], true, device));
        assertTrue(completions.isEmpty());
    }

    private void serveChannelsOneAndThree(MemoryContext<Byte> memory) {
        program(1, 0x0100, 0xff, SINGLE | WRITE);
        program(3, 0x0300, 0xff, SINGLE | WRITE);
        assertTrue(dma.transfer(1, memory, new byte[]{1, 2}, true, device));
        assertTrue(dma.transfer(3, memory, new byte[]{3}, true, device));
        for (int i = 0; i < 3; i++) {
            grant(5);
            dma.releaseBus();
        }
    }

    private void program(int channel, int address, int count, int mode) {
        dma.writeData(2 * channel, address & 0xff);
        dma.writeData(2 * channel, address >>> 8);
        dma.writeData(2 * channel + 1, count & 0xff);
        dma.writeData(2 * channel + 1, count >>> 8);
        dma.writeData(11, mode | channel);
        dma.writeData(10, channel);
    }

    private void grant(int clocks) {
        for (int i = 0; i < clocks; i++) dma.grantBusCycle();
    }
}
