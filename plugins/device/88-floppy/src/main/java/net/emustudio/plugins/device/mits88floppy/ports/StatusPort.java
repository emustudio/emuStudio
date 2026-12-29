/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.ports;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Status port (port 1). Reading gives status register 1 of the current drive; writing selects or deselects a
 * drive. The address is ignored, because the Z80 puts register A or B to the upper byte.
 */
@ThreadSafe
public class StatusPort implements DeviceContext<Byte> {
    private final DiskController controller;

    public StatusPort(DiskController controller) {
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
        return controller.readStatus();
    }

    @Override
    public void write(int address, Byte value) {
        controller.writeStatus(value & 0xFF);
    }

    @Override
    public String toString() {
        return "88-floppy status port";
    }
}
