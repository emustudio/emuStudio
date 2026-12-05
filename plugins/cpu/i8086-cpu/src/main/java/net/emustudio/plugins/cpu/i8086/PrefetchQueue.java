/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.function.IntConsumer;

/** BIU instruction fetch. A transfer occupies four bus clocks before its bytes become visible to the EU. */
final class PrefetchQueue {
    private final int[] queue;
    private final boolean narrow;
    private final MemoryContext<Byte> memory;
    private final IntConsumer clock;
    private int head, count, segment, offset, remaining, transferWidth, restartDelay;
    private boolean full;

    PrefetchQueue(boolean narrow, MemoryContext<Byte> memory, IntConsumer clock) {
        this.narrow = narrow;
        this.memory = memory;
        this.clock = clock;
        queue = new int[narrow ? 4 : 6];
    }

    void reset(int codeSegment, int instructionPointer) {
        head = count = remaining = restartDelay = 0;
        full = false;
        segment = codeSegment;
        offset = instructionPointer;
    }

    int take() {
        while (count == 0) advance(remaining == 0 ? 4 : remaining);
        int value = queue[head];
        head = (head + 1) % queue.length;
        count--;
        if (full && queue.length - count >= nextWidth()) {
            full = false;
            restartDelay = 2;
        }
        return value;
    }

    /** A data or I/O request waits for the current fetch, but takes priority over the next fetch. */
    void finishTransfer() {
        if (remaining > 0) advance(remaining);
    }

    void advance(int clocks) {
        while (clocks > 0) {
            if (restartDelay > 0) {
                int amount = Math.min(clocks, restartDelay);
                clock.accept(amount);
                restartDelay -= amount;
                clocks -= amount;
                continue;
            }
            if (remaining == 0) {
                transferWidth = nextWidth();
                if (queue.length - count < transferWidth) {
                    full = true;
                    clock.accept(clocks);
                    return;
                }
                remaining = 4;
            }
            int amount = Math.min(remaining, clocks);
            clock.accept(amount);
            remaining -= amount;
            clocks -= amount;
            if (remaining != 0) continue;
            for (int i = 0; i < transferWidth; i++) {
                int address = ((segment << 4) + offset) & EmulatorEngine.ADDRESS_MASK;
                queue[(head + count) % queue.length] = memory.read(address) & 0xff;
                count++;
                offset = (offset + 1) & 0xffff;
            }
            full = queue.length - count < nextWidth();
        }
    }

    private int nextWidth() { return !narrow && (offset & 1) == 0 ? 2 : 1; }
}
