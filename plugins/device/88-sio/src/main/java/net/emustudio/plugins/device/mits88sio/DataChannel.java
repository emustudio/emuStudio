/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * Data port of the board. It converts the bytes as the settings say. The address is ignored.
 */
@ThreadSafe
public class DataChannel implements DeviceContext<Byte> {
    private static final byte DELETE_CHAR = 0x7F;
    private static final byte BACKSPACE_CHAR = 0x08;

    private final UART uart;
    private final SioSettings settings;

    public DataChannel(UART uart, SioSettings settings) {
        this.uart = Objects.requireNonNull(uart);
        this.settings = Objects.requireNonNull(settings);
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
        byte data = uart.readData();
        if (settings.isInputToUpperCase() && data >= 'a' && data <= 'z') {
            data = (byte) (data - 'a' + 'A');
        }
        if (settings.isClearInputBit8()) {
            data = (byte) (data & 0x7F);
        }
        return mapCharacter(data);
    }

    @Override
    public void write(int address, Byte value) {
        byte data = value;
        if (settings.isClearOutputBit8()) {
            data = (byte) (data & 0x7F);
        }
        uart.writeData(mapCharacter(data));
    }

    private byte mapCharacter(byte data) {
        if (data == DELETE_CHAR) {
            return settings.getMapDeleteChar().map(data);
        } else if (data == BACKSPACE_CHAR) {
            return settings.getMapBackspaceChar().map(data);
        }
        return data;
    }

    @Override
    public String toString() {
        return "88-SIO data channel";
    }
}
