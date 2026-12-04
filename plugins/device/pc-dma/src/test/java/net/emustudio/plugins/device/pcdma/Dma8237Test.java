/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.emulib.plugin.memory.MemoryContext;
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
        dma.write(4, 0x00);
        dma.write(4, 0x7c);
        dma.write(5, 1);
        dma.write(5, 0);
        dma.setPage(2, 1);
        dma.write(11, 0x46); // Single, device to memory, channel 2
        dma.write(10, 2);
        MemoryContext<Byte> memory = createMock(MemoryContext.class);
        Capture<Byte> first = newCapture();
        Capture<Byte> second = newCapture();
        memory.write(eq(0x17c00), capture(first));
        memory.write(eq(0x17c01), capture(second));
        replay(memory);
        List<Integer> completion = new ArrayList<>();

        assertTrue(dma.transfer(2, memory, new byte[]{0x12, 0x34}, true, completion::add));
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
        assertEquals("Channel 2 terminal count", 4, dma.read(8));
        verify(memory);
    }

    @Test
    public void refreshReachesTerminalCountAfterFourGrantedClocks() {
        Dma8237 dma = new Dma8237();
        dma.reset();
        dma.write(1, 0); // One transfer before terminal count on channel 0.
        dma.write(1, 0);
        dma.write(11, 0x58); // Single, read, auto-initialize, channel 0
        dma.write(10, 0);

        dma.refresh(1);
        for (int i = 0; i < 3; i++) dma.grantBusCycle();

        assertEquals("Only the refresh request is visible before the fourth clock", 0x10, dma.read(8));
        assertTrue(dma.isBusRequested());

        dma.grantBusCycle();

        assertEquals("Channel 0 terminal count", 1, dma.read(8));
        assertFalse(dma.isBusRequested());
    }
}
