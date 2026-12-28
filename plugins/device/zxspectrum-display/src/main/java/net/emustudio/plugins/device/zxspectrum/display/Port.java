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
package net.emustudio.plugins.device.zxspectrum.display;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;

/**
 * Port FEh of the ULA. Writing sets the border colour; reading returns the keys of the half-rows selected by zero bits
 * in the high byte of the address.
 */
@ThreadSafe
public class Port implements DeviceContext<Byte> {
    public static final int NUMBER = 0xFE;

    private final Keyboard keyboard;
    private final Screen screen;

    public Port(Keyboard keyboard, Screen screen) {
        this.keyboard = keyboard;
        this.screen = screen;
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

    /**
     * Reads the keyboard. Bit 6 (EAR) is 1 because no tape is connected, bits 5 and 7 are always 1.
     *
     * @param address 16-bit address; the high byte selects the half-rows
     * @return keys of the selected half-rows in bits 0 - 4, 0 = pressed
     */
    @Override
    public Byte read(int address) {
        return (byte) keyboard.read((address >>> 8) & 0xFF);
    }

    /**
     * Sets the border colour from bits 0 - 2. MIC (bit 3) and the speaker (bit 4) are ignored.
     *
     * @param address 16-bit address
     * @param value   value
     */
    @Override
    public void write(int address, Byte value) {
        screen.setBorder(value);
    }
}
