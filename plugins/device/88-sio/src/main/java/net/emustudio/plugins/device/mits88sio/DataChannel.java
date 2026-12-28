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
