/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/** Port interface of a PC-compatible uPD765 floppy adapter. */
public interface FloppyContext extends DeviceContext<Byte> {
    /** Reads a byte from the data FIFO register. */
    @Override default Byte readData() { return (byte) read(0x3f5); }

    /** Writes a byte to the data FIFO register. */
    @Override default void writeData(Byte value) { write(0x3f5, value & 0xff); }

    @Override default Class<Byte> getDataType() { return Byte.class; }

    /**
     * Read a floppy status register or the next byte of a result.
     * @param port absolute I/O port
     * @return unsigned byte
     */
    int read(int port);
    /**
     * Write a floppy control register or a command byte.
     * @param port absolute I/O port
     * @param value unsigned byte
     */
    void write(int port, int value);
}
