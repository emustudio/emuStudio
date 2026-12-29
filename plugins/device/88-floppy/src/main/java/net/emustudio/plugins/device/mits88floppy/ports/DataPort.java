/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.ports;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Data port (port 3). Reads and writes the bytes of the current sector. The address is ignored, because the Z80
 * puts register A or B to the upper byte.
 */
@ThreadSafe
public class DataPort implements DeviceContext<Byte> {
    private final DiskController controller;

    public DataPort(DiskController controller) {
        this.controller = Objects.requireNonNull(controller);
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
        return true;
    }

    @Override
    public Byte read(int address) {
        return controller.readData();
    }

    @Override
    public void write(int address, Byte value) {
        controller.writeData(value & 0xFF);
    }

    @Override
    public String toString() {
        return "88-floppy data port";
    }
}
