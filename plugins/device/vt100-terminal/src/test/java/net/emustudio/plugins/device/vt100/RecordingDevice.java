/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.io.ByteArrayOutputStream;

class RecordingDevice implements DeviceContext<Byte, Byte> {
    private final ByteArrayOutputStream received = new ByteArrayOutputStream();

    synchronized String received() {
        return received.toString();
    }

    @Override
    public Byte readData(int address) {
        return 0;
    }

    @Override
    public synchronized void writeData(int address, Byte data) {
        received.write(data);
    }

    @Override
    public Class<Byte> getReadType() {
        return Byte.class;
    }

    @Override
    public Class<Byte> getWriteType() {
        return Byte.class;
    }

    @Override
    public String getName() {
        return "Recording device";
    }
}
