/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcxebec.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/** Port and ROM interface of the IBM Xebec ISA fixed-disk adapter. */
public interface FixedDiskContext extends DeviceContext<Byte> {
    /** Reads a byte from the data FIFO register. */
    @Override default Byte readData() { return (byte) read(0x320); }

    /** Writes a byte to the data FIFO register. */
    @Override default void writeData(Byte value) { write(0x320, value & 0xff); }

    @Override default Class<Byte> getDataType() { return Byte.class; }

    /**
     * Read an adapter register. Status reads can advance the handshake.
     * @param port absolute I/O port
     * @return unsigned byte
     */
    int read(int port);
    /**
     * Write an adapter register or command byte.
     * @param port absolute I/O port
     * @param value unsigned byte
     */
    void write(int port, int value);
    /**
     * Offer a pending transfer to DMA after a change in bus state.
     */
    void advance();
    /**
     * Get the material to map in the option-ROM area.
     * @return independent copy of the validated ROM, or an empty array when absent
     */
    byte[] optionRom();
}
