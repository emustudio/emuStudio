/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.ports;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Control port (port 2). Reading moves the head to the next sector and gives status register 2; writing controls
 * the head. The address is ignored, because the Z80 puts register A or B to the upper byte.
 */
@ThreadSafe
public class ControlPort implements DeviceContext<Byte> {
    private final DiskController controller;

    public ControlPort(DiskController controller) {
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
        return controller.readControl();
    }

    @Override
    public void write(int address, Byte value) {
        controller.writeControl(value & 0xFF);
    }

    @Override
    public String toString() {
        return "88-floppy control port";
    }
}
