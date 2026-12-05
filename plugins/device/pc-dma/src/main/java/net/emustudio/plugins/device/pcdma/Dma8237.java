/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.plugins.device.pcdma.api.DmaContext;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.Arrays;
import java.util.function.IntConsumer;

/** XT DMA controller, with external four-bit page registers. */
final class Dma8237 implements DmaContext {
    @Override
    public String getName() {
        return "Intel 8237A DMA";
    }

    // Sample the registers on the Swing thread without acknowledging terminal count or changing the byte pointer.
    synchronized ChannelStatus[] snapshot() {
        int maskBits = mask;
        int terminalBits = terminal;
        ChannelStatus[] channels = new ChannelStatus[page.length];
        for (int channel = 0; channel < page.length; channel++) {
            int bit = 1 << channel;
            channels[channel] = new ChannelStatus(page[channel], current[channel * 2], current[channel * 2 + 1],
                    (maskBits & bit) != 0, (terminalBits & bit) != 0);
        }
        return channels;
    }

    private final int[] current = new int[8], initial = new int[8];
    private final int[] page = new int[4], mode = new int[4];
    private final Transfer[] transfers = new Transfer[4];
    private boolean high, refreshPending, releasePending;
    private int command, mask, terminal, request, deviceRequests, priority, clocks;
    private int activeChannel = -1;

    synchronized void reset() {
        Arrays.fill(current, 0);
        Arrays.fill(initial, 0);
        Arrays.fill(page, 0);
        Arrays.fill(mode, 0);
        Arrays.fill(transfers, null);
        deviceRequests = 0;
        masterClear();
    }

    private void masterClear() {
        command = terminal = request = priority = 0;
        mask = 15;
        high = refreshPending = releasePending = false;
        activeChannel = -1;
    }

    @Override public synchronized Integer readData(int port) {
        if (port < 8) {
            int value = (current[port] >>> (high ? 8 : 0)) & 0xff;
            high = !high;
            return value;
        }
        if (port == 8) {
            int result = terminal | ((request | deviceRequests | (refreshPending ? 1 : 0)) << 4);
            terminal = 0;
            return result;
        }
        return 0xff;
    }

    @Override public synchronized void writeData(int port, Integer value) {
        if (port < 8) {
            int shift = high ? 8 : 0;
            initial[port] = (initial[port] & ~(0xff << shift)) | (value << shift);
            current[port] = initial[port];
            high = !high;
            return;
        }
        int bit = 1 << (value & 3);
        switch (port) {
            case 8: command = value; break;
            case 9: request = (value & 4) != 0 ? request | bit : request & ~bit; break;
            case 10: mask = (value & 4) != 0 ? mask | bit : mask & ~bit; break;
            case 11: mode[value & 3] = value; break;
            case 12: high = false; break;
            case 13: masterClear(); break;
            case 14: mask = 0; break;
            case 15: mask = value & 15; break;
            default: break;
        }
    }

    @Override public synchronized void setPage(int channel, int value) { page[channel] = value & 15; }

    @Override public boolean isEnabled(int channel) { return (command & 4) == 0 && (mask & (1 << channel)) == 0; }

    @Override public boolean transfer(int channel, MemoryContext<Byte> memory, byte[] buffer, boolean toMemory,
                                      IntConsumer completion) {
        int type = (mode[channel] >>> 2) & 3;
        if (buffer.length == 0 || transfers[channel] != null || type != 0 && type != (toMemory ? 1 : 2)) {
            return false;
        }
        transfers[channel] = new Transfer(memory, buffer, toMemory, completion);
        deviceRequests |= 1 << channel;
        return true;
    }

    @Override public void cancelTransfer(int channel) {
        transfers[channel] = null;
        deviceRequests &= ~(1 << channel);
        if (activeChannel == channel) activeChannel = -1;
    }

    @Override public void refresh(int requests) {
        if (requests > 0) refreshPending = true;
    }

    private int eligibleRequests() {
        return (command & 4) == 0 ? (deviceRequests | (refreshPending ? 1 : 0)) & ~mask : 0;
    }

    @Override public boolean isBusRequested() {
        return activeChannel >= 0 || !releasePending && eligibleRequests() != 0;
    }

    @Override public void releaseBus() {
        releasePending = false;
    }

    @Override public void grantBusCycle() {
        if (activeChannel < 0) {
            int pending = eligibleRequests();
            if (releasePending || pending == 0) return;
            int channel = priority;
            while ((pending & (1 << channel)) == 0) channel = (channel + 1) & 3;
            activeChannel = channel;
            // The XT requires four clocks for refresh and five for its normal DMA data transfers.
            clocks = transfers[channel] == null ? 4 : 5;
        }
        if (--clocks != 0) return;

        int channel = activeChannel;
        Transfer transfer = transfers[channel];
        if (transfer == null) refreshPending = false;
        else moveByte(channel, transfer);
        boolean terminalCount = current[channel * 2 + 1] == 0;
        advance(channel);

        boolean complete = transfer == null || terminalCount || transfer.position == transfer.buffer.length;
        boolean single = transfer == null || (mode[channel] & 0xc0) == 0x40;
        if (complete || single) {
            activeChannel = -1;
            releasePending = single;
            if ((command & 0x10) != 0) priority = (channel + 1) & 3;
        } else {
            clocks = 5;
        }
        if (transfer != null && complete) {
            cancelTransfer(channel);
            transfer.completion.accept(transfer.position);
        }
    }

    private void moveByte(int channel, Transfer transfer) {
        int address = (page[channel] << 16) | current[channel * 2];
        if (((mode[channel] >>> 2) & 3) != 0) {
            if (transfer.toMemory) transfer.memory.write(address, transfer.buffer[transfer.position]);
            else transfer.buffer[transfer.position] = transfer.memory.read(address);
        }
        transfer.position++;
    }

    private synchronized void advance(int ch) {
        int address = 2 * ch, count = address + 1;
        current[address] = (current[address] + ((mode[ch] & 0x20) == 0 ? 1 : -1)) & 0xffff;
        current[count] = (current[count] - 1) & 0xffff;
        if (current[count] == 0xffff) {
            terminal |= 1 << ch;
            request &= ~(1 << ch);
            if ((mode[ch] & 0x10) != 0) {
                current[address] = initial[address];
                current[count] = initial[count];
            } else {
                mask |= 1 << ch;
            }
        }
    }

    static final class ChannelStatus {
        final int page, address, count;
        final boolean masked, terminalCount;

        ChannelStatus(int page, int address, int count, boolean masked, boolean terminalCount) {
            this.page = page;
            this.address = address;
            this.count = count;
            this.masked = masked;
            this.terminalCount = terminalCount;
        }
    }

    private static final class Transfer {
        final MemoryContext<Byte> memory;
        final byte[] buffer;
        final boolean toMemory;
        final IntConsumer completion;
        int position;

        Transfer(MemoryContext<Byte> memory, byte[] buffer, boolean toMemory, IntConsumer completion) {
            this.memory = memory;
            this.buffer = buffer;
            this.toMemory = toMemory;
            this.completion = completion;
        }
    }
}
