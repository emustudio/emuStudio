/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
