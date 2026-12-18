/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;

import java.util.Arrays;

/**
 * Intel 8237A DMA controller with the XT's external four-bit page registers.
 */
final class Dma8237 implements DmaContext {
    private static final int CHANNELS = 4;
    // The XT needs four clocks for a refresh cycle and five for a data transfer.
    private static final int REFRESH_CLOCKS = 4, TRANSFER_CLOCKS = 5;
    private static final int COMMAND_DISABLE = 0x04, COMMAND_ROTATE = 0x10;
    private static final int MODE_SELECT = 0xc0, MODE_SINGLE = 0x40, MODE_DECREMENT = 0x20, MODE_AUTO_INITIALIZE = 0x10;
    private static final int TYPE_VERIFY = 0, TYPE_WRITE = 1, TYPE_READ = 2;

    // Ports 0-7: channel n has its address at 2n and its count at 2n + 1.
    private final int[] current = new int[8], base = new int[8];
    private final int[] page = new int[CHANNELS], mode = new int[CHANNELS];
    private final Transfer[] transfers = new Transfer[CHANNELS];
    private int command, mask, terminal, request, deviceRequests, priority, activeChannel, clocks;
    private boolean highByte, refreshPending, releasePending;

    Dma8237() {
        reset();
    }

    private static boolean isSet(int bits, int channel) {
        return (bits & (1 << channel)) != 0;
    }

    @Override
    public String getName() {
        return "Intel 8237A DMA";
    }

    synchronized void reset() {
        Arrays.fill(current, 0);
        Arrays.fill(base, 0);
        Arrays.fill(page, 0);
        Arrays.fill(mode, 0);
        Arrays.fill(transfers, null);
        deviceRequests = 0;
        masterClear();
    }

    // Unlike a status read, this leaves terminal count and the byte pointer unchanged.
    synchronized ChannelStatus[] snapshot() {
        ChannelStatus[] channels = new ChannelStatus[CHANNELS];
        for (int channel = 0; channel < CHANNELS; channel++) {
            channels[channel] = new ChannelStatus(page[channel], current[2 * channel], current[2 * channel + 1],
                    isSet(mask, channel), isSet(terminal, channel));
        }
        return channels;
    }

    @Override
    public synchronized Integer readData(int port) {
        if (port < 8) {
            int value = (current[port] >>> (highByte ? 8 : 0)) & 0xff;
            highByte = !highByte;
            return value;
        }
        if (port != 8) return 0xff;
        int status = terminal | ((request | hardwareRequests()) << 4);
        terminal = 0;
        return status;
    }

    @Override
    public synchronized void writeData(int port, Integer value) {
        if (port < 8) {
            int shift = highByte ? 8 : 0;
            base[port] = (base[port] & ~(0xff << shift)) | (value << shift);
            current[port] = base[port];
            highByte = !highByte;
            return;
        }
        int bit = 1 << (value & 3);
        switch (port) {
            case 8:
                command = value;
                break;
            case 9:
                request = (value & 4) != 0 ? request | bit : request & ~bit;
                break;
            case 10:
                mask = (value & 4) != 0 ? mask | bit : mask & ~bit;
                break;
            case 11:
                mode[value & 3] = value;
                break;
            case 12:
                highByte = false;
                break;
            case 13:
                masterClear();
                break;
            case 14:
                mask = 0;
                break;
            case 15:
                mask = value & 15;
                break;
            default:
                break;
        }
    }

    @Override
    public synchronized void setPage(int channel, int value) {
        page[channel] = value & 15;
    }

    @Override
    public boolean isEnabled(int channel) {
        return (command & COMMAND_DISABLE) == 0 && !isSet(mask, channel);
    }

    @Override
    public boolean transfer(int channel, MemoryContext<Byte> memory, byte[] buffer, boolean toMemory,
                            Completion completion) {
        int type = transferType(channel);
        boolean directionMatches = type == TYPE_VERIFY || type == (toMemory ? TYPE_WRITE : TYPE_READ);
        if (buffer.length == 0 || transfers[channel] != null || !directionMatches) return false;
        transfers[channel] = new Transfer(memory, buffer, toMemory, completion);
        deviceRequests |= 1 << channel;
        return true;
    }

    @Override
    public void cancelTransfer(int channel) {
        transfers[channel] = null;
        deviceRequests &= ~(1 << channel);
        if (activeChannel == channel) activeChannel = -1;
    }

    @Override
    public void refresh(int requests) {
        if (requests > 0) refreshPending = true;
    }

    @Override
    public boolean isBusRequested() {
        return activeChannel >= 0 || nextChannel() >= 0;
    }

    @Override
    public void releaseBus() {
        releasePending = false;
    }

    @Override
    public void grantBusCycle() {
        if (activeChannel < 0) {
            activeChannel = nextChannel();
            if (activeChannel < 0) return;
            clocks = transfers[activeChannel] == null ? REFRESH_CLOCKS : TRANSFER_CLOCKS;
        }
        if (--clocks != 0) return;

        int channel = activeChannel;
        Transfer transfer = transfers[channel];
        if (transfer == null) refreshPending = false;
        else moveByte(channel, transfer);
        boolean terminalCount = advance(channel);

        boolean complete = transfer == null || terminalCount || transfer.position == transfer.buffer.length;
        boolean single = transfer == null || (mode[channel] & MODE_SELECT) == MODE_SINGLE;
        if (complete || single) {
            activeChannel = -1;
            releasePending = single;
            if ((command & COMMAND_ROTATE) != 0) priority = (channel + 1) & 3;
        } else {
            clocks = TRANSFER_CLOCKS;
        }
        if (transfer != null && complete) {
            cancelTransfer(channel);
            transfer.completion.transferCompleted(transfer.position, terminalCount);
        }
    }

    // The highest-priority unmasked device or refresh request, or -1 while the controller is disabled or the CPU
    // holds the bus. Software requests only show in the status register.
    private int nextChannel() {
        int pending = hardwareRequests() & ~mask;
        if (releasePending || (command & COMMAND_DISABLE) != 0 || pending == 0) return -1;
        int channel = priority;
        while (!isSet(pending, channel)) channel = (channel + 1) & 3;
        return channel;
    }

    private int hardwareRequests() {
        return deviceRequests | (refreshPending ? 1 : 0);
    }

    private void moveByte(int channel, Transfer transfer) {
        if (transferType(channel) != TYPE_VERIFY) {
            int address = (page[channel] << 16) | current[2 * channel];
            if (transfer.toMemory) transfer.memory.write(address, transfer.buffer[transfer.position]);
            else transfer.buffer[transfer.position] = transfer.memory.read(address);
        }
        transfer.position++;
    }

    // Returns true when the count wraps past zero, which is terminal count.
    private synchronized boolean advance(int channel) {
        int address = 2 * channel, count = address + 1;
        current[address] = (current[address] + ((mode[channel] & MODE_DECREMENT) == 0 ? 1 : -1)) & 0xffff;
        current[count] = (current[count] - 1) & 0xffff;
        if (current[count] != 0xffff) return false;

        terminal |= 1 << channel;
        request &= ~(1 << channel);
        if ((mode[channel] & MODE_AUTO_INITIALIZE) != 0) {
            current[address] = base[address];
            current[count] = base[count];
        } else {
            mask |= 1 << channel;
        }
        return true;
    }

    private void masterClear() {
        command = terminal = request = priority = 0;
        mask = 15;
        highByte = refreshPending = releasePending = false;
        activeChannel = -1;
    }

    private int transferType(int channel) {
        return (mode[channel] >>> 2) & 3;
    }

    static final class ChannelStatus {
        final int page, address, count;
        final boolean masked, terminalCount;

        private ChannelStatus(int page, int address, int count, boolean masked, boolean terminalCount) {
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
        final Completion completion;
        int position;

        Transfer(MemoryContext<Byte> memory, byte[] buffer, boolean toMemory, Completion completion) {
            this.memory = memory;
            this.buffer = buffer;
            this.toMemory = toMemory;
            this.completion = completion;
        }
    }
}
