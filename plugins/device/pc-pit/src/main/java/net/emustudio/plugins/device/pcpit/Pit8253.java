/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import net.emustudio.plugins.device.pcpit.api.PitContext;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Three 8253 channels driven by the motherboard's PIT clock.
 */
final class Pit8253 implements PitContext {
    private final Counter[] counters = {new Counter(), new Counter(), new Counter()};

    Pit8253() {
        reset();
    }

    @Override
    public String getName() {
        return "Intel 8253 PIT";
    }

    @Override
    public Integer readData(int port) {
        return port == 3 ? 0xff : counters[port & 3].read();
    }

    @Override
    public synchronized void writeData(int port, Integer value) {
        if (port != 3) counters[port & 3].write(value);
        else if ((value >>> 6) < 3) counters[value >>> 6].configure(value);
    }

    @Override
    public int advance(int channel, int ticks) {
        return ticks > 0 ? counters[channel].advance(ticks) : 0;
    }

    @Override
    public void gate(int channel, boolean high) {
        counters[channel].gate(high);
    }

    @Override
    public boolean output(int channel) {
        return counters[channel].output();
    }

    synchronized void reset() {
        // Gates 0 and 1 are tied high. The board drives gate 2.
        for (int i = 0; i < counters.length; i++) counters[i].reset(i != 2);
    }

    synchronized List<ChannelStatus> snapshot() {
        return Arrays.stream(counters).map(ChannelStatus::new).collect(Collectors.toList());
    }

    static final class ChannelStatus {
        final int mode, count, registerValue;
        final boolean bcd;

        private ChannelStatus(Counter counter) {
            mode = counter.mode;
            bcd = counter.bcd;
            count = counter.countValue();
            registerValue = Counter.encodeCount(count, bcd);
        }
    }

    private static final class Counter {
        private int mode, access, reload, latch, lower;
        // The GUI samples this while the emulation thread advances the timer.
        private volatile int remaining;
        private boolean gate, bcd, haveLower, readUpper, armed, triggered;

        private static int encodeCount(int value, boolean bcd) {
            if (!bcd) return value & 0xffff;
            int packed = 0;
            for (int i = 0; i < 4; i++) {
                packed |= (value % 10) << (i * 4);
                value /= 10;
            }
            return packed;
        }

        private static int decimal(int value) {
            return (value & 15) + 10 * ((value >>> 4) & 15)
                    + 100 * ((value >>> 8) & 15) + 1000 * (value >>> 12);
        }

        void reset(boolean gate) {
            mode = reload = remaining = lower = 0;
            access = 3;
            latch = -1;
            this.gate = gate;
            bcd = haveLower = readUpper = armed = triggered = false;
        }

        void configure(int value) {
            int format = (value >>> 4) & 3;
            if (format == 0) {
                if (latch < 0) latch = count();
                return;
            }
            access = format;
            int selectedMode = (value >>> 1) & 7;
            mode = selectedMode >= 6 ? selectedMode - 4 : selectedMode;
            bcd = (value & 1) != 0;
            haveLower = readUpper = armed = triggered = false;
            latch = -1;
        }

        void write(int value) {
            if (access == 3 && !haveLower) {
                lower = value;
                haveLower = true;
                return;
            }
            int raw = access == 3 ? (value << 8) | lower : access == 2 ? value << 8 : value;
            reload = bcd ? decimal(raw) : raw;
            if (reload == 0) reload = bcd ? 10000 : 65536;
            remaining = reload;
            armed = true;
            triggered = mode != 1 && mode != 5;
            haveLower = false;
        }

        int read() {
            int value = latch >= 0 ? latch : count();
            int result = (access == 2 || access == 3 && readUpper) ? value >>> 8 : value & 0xff;
            if (access != 3 || readUpper) latch = -1;
            if (access == 3) readUpper = !readUpper;
            return result & 0xff;
        }

        void gate(boolean value) {
            if (!gate && value && mode != 0 && mode != 4) {
                remaining = reload;
                triggered = true;
            }
            gate = value;
        }

        int advance(int ticks) {
            if (!armed || !triggered || !gate && mode != 1 && mode != 5) return 0;
            if (mode == 2 || mode == 3) {
                if (ticks < remaining) {
                    remaining -= ticks;
                    return 0;
                }
                int excess = ticks - remaining;
                remaining = reload - excess % reload;
                return 1 + excess / reload;
            }
            boolean boundary = remaining > 0 && remaining <= ticks;
            remaining = Math.max(-1, remaining - ticks);
            return boundary ? 1 : 0;
        }

        boolean output() {
            switch (mode) {
                case 0:
                    return armed && remaining <= 0;
                case 1:
                    return !triggered || remaining <= 0;
                case 2:
                    return !gate || !armed || remaining != 1;
                case 3:
                    return !gate || !armed || remaining > reload / 2;
                default:
                    return !armed || remaining != 0;
            }
        }

        private int count() {
            return encodeCount(countValue(), bcd);
        }

        private int countValue() {
            int value = Math.max(0, remaining);
            if (mode == 3) {
                int half = reload / 2;
                value = value > half ? value * 2 - reload : value * 2;
            }
            return value;
        }
    }
}
