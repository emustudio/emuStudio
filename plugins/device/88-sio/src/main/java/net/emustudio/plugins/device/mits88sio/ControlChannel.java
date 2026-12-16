/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.util.Objects;

public class ControlChannel implements DeviceContext<Integer, Integer> {
    private final UART uart;

    public ControlChannel(UART uart) {
        this.uart = Objects.requireNonNull(uart);
    }

    @Override
    public Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    public Class<Integer> getWriteType() {
        return Integer.class;
    }

    @Override
    public Integer readData(int portAddress) {
        return uart.getStatus() & 0xFF;
    }

    @Override
    public void writeData(int portAddress, Integer data) {
        uart.setStatus(data.byteValue());
    }

    @Override
    public String getName() {
        return "88-SIO Control Channel";
    }
}
