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
    @Test
    @SuppressWarnings("unchecked")
    public void singleTransfersUseFiveGrantedClocksPerByteAndReturnTheBus() {
        Dma8237 dma = new Dma8237();
        dma.reset();
        dma.writeData(4, 0x00);
        dma.writeData(4, 0x7c);
        dma.writeData(5, 1);
        dma.writeData(5, 0);
        dma.setPage(2, 1);
        dma.writeData(11, 0x46); // Single, device to memory, channel 2
        dma.writeData(10, 2);
        MemoryContext<Byte> memory = createMock(MemoryContext.class);
        Capture<Byte> first = newCapture();
        Capture<Byte> second = newCapture();
        memory.write(eq(0x17c00), capture(first));
        memory.write(eq(0x17c01), capture(second));
        replay(memory);
        List<Integer> completion = new ArrayList<>();

        DmaContext.Completion device = new DmaContext.Completion() {
            @Override public String getName() { return "Test DMA device"; }
            @Override public void transferCompleted(int bytes) { completion.add(bytes); }
        };
        assertTrue(dma.transfer(2, memory, new byte[]{0x12, 0x34}, true, device));
        for (int i = 0; i < 4; i++) dma.grantBusCycle();

        assertTrue(dma.isBusRequested());
        assertFalse("Memory must not be written before the fifth granted clock", first.hasCaptured());
        assertTrue(completion.isEmpty());

        dma.grantBusCycle();

        assertEquals(Byte.valueOf((byte) 0x12), first.getValue());
        assertFalse(second.hasCaptured());
        assertFalse("Single mode returns the bus after the first byte", dma.isBusRequested());

        dma.releaseBus();
        assertTrue(dma.isBusRequested());
        for (int i = 0; i < 5; i++) dma.grantBusCycle();

        assertEquals(Byte.valueOf((byte) 0x34), second.getValue());
        assertEquals(List.of(2), completion);
        assertEquals("Channel 2 terminal count", 4, dma.readData(8).intValue());
        verify(memory);
    }

    @Test
    public void refreshReachesTerminalCountAfterFourGrantedClocks() {
        Dma8237 dma = new Dma8237();
        dma.reset();
        dma.writeData(1, 0); // One transfer before terminal count on channel 0.
        dma.writeData(1, 0);
        dma.writeData(11, 0x58); // Single, read, auto-initialize, channel 0
        dma.writeData(10, 0);

        dma.refresh(1);
        for (int i = 0; i < 3; i++) dma.grantBusCycle();

        assertEquals("Only the refresh request is visible before the fourth clock", 0x10, dma.readData(8).intValue());
        assertTrue(dma.isBusRequested());

        dma.grantBusCycle();

        assertEquals("Channel 0 terminal count", 1, dma.readData(8).intValue());
        assertFalse(dma.isBusRequested());
    }
}
