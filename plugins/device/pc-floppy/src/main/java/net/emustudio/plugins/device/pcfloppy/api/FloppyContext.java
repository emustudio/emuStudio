/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy.api;

import net.emustudio.emulib.plugin.Context;

/**
 * Port interface of a PC-compatible uPD765 floppy adapter.
 */
public interface FloppyContext extends Context {
    /**
     * Number of drive units on the adapter.
     */
    int DRIVE_COUNT = 4;

    /**
     * Read a floppy status register or the next byte of a result.
     *
     * @param port absolute I/O port
     * @return unsigned byte
     */
    int read(int port);

    /**
     * Write a floppy control register or a command byte.
     *
     * @param port  absolute I/O port
     * @param value unsigned byte
     */
    void write(int port, int value);
}
