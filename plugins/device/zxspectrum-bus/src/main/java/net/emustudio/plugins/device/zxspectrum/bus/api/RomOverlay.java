/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus.api;

/**
 * ROM of an external device, which can replace the ROM of the computer. The emulation thread calls all methods; other
 * threads can call {@link #isActive()} and {@link #read(int)}.
 */
public interface RomOverlay {
    /**
     * Size of the ROM: it is at addresses 0 - 0x3FFF.
     */
    int SIZE = 0x4000;

    /**
     * Called before the CPU reads an opcode or its prefix, so the overlay can turn on or off for this read already.
     *
     * @param address  address of the opcode
     * @param basicRom true if the ROM page with 48K BASIC is selected
     */
    void opcodeFetch(int address, boolean basicRom);

    /**
     * Tells whether the overlay replaces the ROM of the computer now.
     *
     * @return true if it does
     */
    boolean isActive();

    /**
     * Reads a value.
     *
     * @param address address from 0 to 0x3FFF
     * @return value
     */
    byte read(int address);

    /**
     * Called when the bus is reset.
     */
    void reset();
}
