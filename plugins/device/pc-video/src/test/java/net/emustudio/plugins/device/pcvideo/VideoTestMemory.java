/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import static org.easymock.EasyMock.*;

final class VideoTestMemory {
    private VideoTestMemory() {
    }

    @SuppressWarnings("unchecked")
    static MemoryContext<Byte> videoMemory(int baseAddress, byte[] vram) {
        MemoryContext<Byte> memory = mock(MemoryContext.class);
        // A CPU read has side effects. A video snapshot may only peek inside its VRAM window.
        expect(memory.peek(anyInt())).andAnswer(() -> {
            int address = getCurrentArgument(0);
            return vram[address - baseAddress];
        }).anyTimes();
        replay(memory);
        return memory;
    }
}
