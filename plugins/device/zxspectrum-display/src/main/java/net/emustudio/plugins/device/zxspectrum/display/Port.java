/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
