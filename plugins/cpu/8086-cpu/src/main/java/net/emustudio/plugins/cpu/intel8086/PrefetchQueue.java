/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * BIU instruction fetch with READY wait states and arbitration between transfers.
 */
final class PrefetchQueue {
    private final int[] queue;
    private final boolean narrow;
    private final MemoryContext<Byte> memory;
    private final IntConsumer clock;
    private final BooleanSupplier ready;
    private final BooleanSupplier grantBusCycle;
    private int head, count, segment, offset, remaining, transferWidth, transferSegment, restartDelay;
    private boolean full, suspended, finishQueueFill, dataTail;

    PrefetchQueue(boolean narrow, MemoryContext<Byte> memory, IntConsumer clock,
                  BooleanSupplier ready, BooleanSupplier grantBusCycle) {
        this.narrow = narrow;
        this.memory = memory;
        this.clock = clock;
        this.ready = ready;
        this.grantBusCycle = grantBusCycle;
        queue = new int[narrow ? 4 : 6];
    }

    void reset(int codeSegment, int instructionPointer) {
        head = count = remaining = restartDelay = 0;
        full = suspended = finishQueueFill = dataTail = false;
        segment = codeSegment;
        offset = instructionPointer;
    }

    void reset(int codeSegment, int instructionPointer, byte[] contents) {
        if (contents.length > queue.length) throw new IllegalArgumentException("Invalid prefetch queue length");
        reset(codeSegment, (instructionPointer + contents.length) & 0xffff);
        for (byte value : contents) queue[count++] = value & 0xff;
        full = queue.length - count < nextWidth();
    }

    void awaitByte() {
        awaitBytes(1);
    }

    void awaitBytes(int bytes) {
        while (count < bytes) advance(remaining == 0 ? 4 : remaining);
    }

    int take() {
        awaitByte();
        int value = queue[head];
        head = (head + 1) % queue.length;
        count--;
        if (full && queue.length - count >= nextWidth()) {
            full = false;
            restartDelay = 2;
        }
        return value;
    }

    /**
     * A data or I/O request waits for the current fetch, but takes priority over the next fetch.
     */
    void finishTransfer() {
        if (dataTail) advance(1);
        while (remaining > 0) advance(remaining);
    }

    /**
     * Let an active fetch finish while the EU works out the replacement instruction stream.
     */
    void suspend() {
        suspended = true;
    }

    boolean fetchExtendsPastNextClock() {
        return remaining > 1;
    }

    boolean isFinishingFetch() {
        return remaining == 1;
    }

    boolean isFetching() {
        return remaining != 0;
    }

    boolean isFull() {
        return full;
    }

    boolean canStartFetch() {
        return remaining == 0 && !dataTail && restartDelay == 0
                && (!suspended || finishQueueFill && count == 0) && queue.length - count >= nextWidth();
    }

    void suspendAfterQueueFill() {
        suspended = true;
        finishQueueFill = true;
    }

    void resume() {
        suspended = finishQueueFill = false;
    }

    void changeSegment(int newSegment) {
        segment = newSegment;
    }

    /**
     * The EU has received the data, but T4 still uses the bus for one clock.
     */
    void finishDataTransferNextClock() {
        dataTail = true;
    }

    void advance(int clocks) {
        while (clocks > 0) {
            if (dataTail) {
                clock.accept(1);
                dataTail = false;
                clocks--;
                continue;
            }
            if (remaining == 0 && grantBusCycle.getAsBoolean()) {
                if (restartDelay > 0) restartDelay--;
                clocks--;
                continue;
            }
            if (restartDelay > 0) {
                clock.accept(1);
                restartDelay--;
                clocks--;
                continue;
            }
            if (remaining == 0) {
                if (!canStartFetch()) {
                    if (!suspended) full = true;
                    clock.accept(1);
                    clocks--;
                    continue;
                }
                transferWidth = nextWidth();
                transferSegment = segment;
                remaining = 4;
            }
            if (remaining == 1 && !ready.getAsBoolean()) {
                clock.accept(1);
                clocks--;
                continue;
            }
            if (remaining == 1) {
                // The bus supplies the bytes before T4. Make them visible to the EU after T4.
                for (int i = 0; i < transferWidth; i++) {
                    int address = ((transferSegment << 4) + offset) & EmulatorEngine.ADDRESS_MASK;
                    queue[(head + count + i) % queue.length] = memory.read(address) & 0xff;
                    offset = (offset + 1) & 0xffff;
                }
            }
            int amount = remaining == 1 ? 1 : Math.min(remaining - 1, clocks);
            clock.accept(amount);
            remaining -= amount;
            clocks -= amount;
            if (remaining != 0) continue;
            count += transferWidth;
            full = queue.length - count < nextWidth();
        }
    }

    private int nextWidth() {
        return !narrow && (offset & 1) == 0 ? 2 : 1;
    }
}
