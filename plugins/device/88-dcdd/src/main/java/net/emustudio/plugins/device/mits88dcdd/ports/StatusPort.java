/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.mits88dcdd.ports;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.mits88dcdd.drive.DiskController;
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
        return "88-DCDD status port";
    }
}
