/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * Port interface of a PC-compatible uPD765 floppy adapter. Use absolute I/O port addresses.
 */
public interface FloppyContext extends DeviceContext<Integer> {
    /**
     * Number of drive units on the adapter.
     */
    int DRIVE_COUNT = 4;

    @Override
    default Class<Integer> getDataType() {
        return Integer.class;
    }

    @Override
    default boolean canRead() {
        return true;
    }

    @Override
    default boolean canWrite() {
        return true;
    }
}
