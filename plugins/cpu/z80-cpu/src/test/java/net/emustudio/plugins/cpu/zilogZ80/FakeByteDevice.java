/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.emulib.plugin.device.DeviceContext;

public class FakeByteDevice implements DeviceContext<Integer, Integer> {
    private byte value;

    @Override
    public Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    public Class<Integer> getWriteType() {
        return Integer.class;
    }

    public byte getValue() {
        return value;
    }

    public void setValue(byte value) {
        this.value = value;
    }

    @Override
    public Integer readData(int portAddress) {
        return value & 0xFF;
    }

    @Override
    public void writeData(int portAddress, Integer value) {
        this.value = value.byteValue();
    }

    @Override
    public String getName() {
        return toString();
    }

    @Override
    public String toString() {
        return "FakeByteDevice";
    }
}
