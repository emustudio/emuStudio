/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.util.Objects;

public class DataChannel implements DeviceContext<Integer, Integer> {
    private final static byte DELETE_CHAR = 0x7F;
    private final static byte BACKSPACE_CHAR = 0x08;
    private final SioUnitSettings settings;
    private final UART uart;

    public DataChannel(SioUnitSettings settings, UART uart) {
        this.settings = Objects.requireNonNull(settings);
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
        byte data = uart.readBuffer();
        data = settings.isInputToUpperCase() ? (byte) Character.toUpperCase((char) (data & 0xFF)) : data;
        data = settings.isClearInputBit8() ? (byte) (data & 0x7F) : data;
        return mapCharacter(data) & 0xFF;
    }

    @Override
    public void writeData(int portAddress, Integer data) {
        byte output = settings.isClearOutputBit8() ? (byte) (data & 0x7F) : data.byteValue();
        uart.sendToDevice(mapCharacter(output));
    }

    @Override
    public String getName() {
        return "88-SIO Data Channel";
    }

    private byte mapCharacter(byte data) {
        if (data == DELETE_CHAR) {
            data = settings.getMapDeleteChar() == SioUnitSettings.MAP_CHAR.BACKSPACE ? BACKSPACE_CHAR : DELETE_CHAR;
        }
        if (data == BACKSPACE_CHAR) {
            data = settings.getMapBackspaceChar() == SioUnitSettings.MAP_CHAR.DELETE ? DELETE_CHAR : BACKSPACE_CHAR;
        }
        return data;
    }
}
