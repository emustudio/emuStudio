/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.altair8800.frontpanel;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Switches A15 - A0. The CPU reads the upper eight of them (sense switches) from a port; the lower eight are also data
 * switches of the panel.
 */
@ThreadSafe
public final class AddressSwitches implements DeviceContext<Byte> {
    public static final int COUNT = 16;

    private final AtomicInteger state = new AtomicInteger();

    public void set(int bit, boolean up) {
        int mask = 1 << bit;
        state.updateAndGet(current -> up ? current | mask : current & ~mask);
    }

    public int getAddress() {
        return state.get();
    }

    public byte getData() {
        return (byte) state.get();
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }

    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return false;
    }

    @Override
    public Byte read(int port) {
        return (byte) (state.get() >>> 8);
    }

    @Override
    public void write(int port, Byte value) {
        // switches cannot be moved by the CPU
    }
}
