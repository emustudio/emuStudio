/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.emulib.plugin.device.DeviceContext;

public class FakeByteDevice implements DeviceContext<Byte> {
    private byte value;
    private int lastAddress = -1;

    public byte getValue() {
        return value;
    }

    public void setValue(byte value) {
        this.value = value;
    }

    public int getLastAddress() {
        return lastAddress;
    }

    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }

    @Override
    public Byte read(int address) {
        lastAddress = address;
        return value;
    }

    @Override
    public void write(int address, Byte value) {
        lastAddress = address;
        this.value = value;
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }
}
