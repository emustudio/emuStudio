/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.plugins.device.pcdma.api.DmaContext;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.Arrays;

/** XT DMA controller, with external four-bit page registers. */
final class Dma8237 implements DmaContext {
    String snapshot() {
        return String.format("Mask %Xh   Terminal count %Xh%nChannel 0  %X:%04X  count %04Xh%nChannel 1  %X:%04X  count %04Xh%nChannel 2  %X:%04X  count %04Xh%nChannel 3  %X:%04X  count %04Xh", mask, terminal, page[0], current[0], current[1], page[1], current[2], current[3], page[2], current[4], current[5], page[3], current[6], current[7]);
    }

    private final int[] current = new int[8], initial = new int[8];
    private final int[] page = new int[4], mode = new int[4];
    private boolean high;
    private int command, mask, terminal, request;

    void reset() {
        Arrays.fill(current, 0);
        Arrays.fill(initial, 0);
        Arrays.fill(page, 0);
        Arrays.fill(mode, 0);
        masterClear();
    }

    private void masterClear() {
        command = terminal = request = 0;
        mask = 15;
        high = false;
    }

    @Override public int read(int port) {
        if (port < 8) {
            int value = (current[port] >>> (high ? 8 : 0)) & 0xff;
            high = !high;
            return value;
        }
        if (port == 8) {
            int result = terminal | (request << 4);
            terminal = 0;
            return result;
        }
        return 0xff;
    }

    @Override public void write(int port, int value) {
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

    @Override public void setPage(int channel, int value) { page[channel] = value & 15; }

    @Override public boolean isEnabled(int channel) { return (command & 4) == 0 && (mask & (1 << channel)) == 0; }

    @Override public int transfer(int channel, MemoryContext<Byte> memory, byte[] buffer, boolean toMemory) {
        if (!isEnabled(channel)) return 0;
        int type = (mode[channel] >>> 2) & 3;
        if (type != 0 && type != (toMemory ? 1 : 2)) return 0;
        int count = Math.min(buffer.length, current[channel * 2 + 1] + 1);
        for (int i = 0; i < count; i++) {
            int location = (page[channel] << 16) | current[channel * 2];
            if (type != 0) {
                if (toMemory) memory.write(location, buffer[i]);
                else buffer[i] = memory.read(location);
            }
            advance(channel);
        }
        return count;
    }

    @Override public void refresh(int ticks) {
        while (ticks-- > 0 && isEnabled(0)) advance(0);
    }

    private void advance(int ch) {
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
}
