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
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Status port of the board. Reading returns the status, writing enables interrupts. The address is ignored.
 */
@ThreadSafe
public class ControlChannel implements DeviceContext<Byte> {
    private final UART uart;

    public ControlChannel(UART uart) {
        this.uart = Objects.requireNonNull(uart);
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
        return uart.readStatus();
    }

    @Override
    public void write(int address, Byte value) {
        uart.writeControl(value);
    }

    @Override
    public String toString() {
        return "88-SIO control channel";
    }
}
