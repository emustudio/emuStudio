/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * Port and ROM interface of the IBM Xebec ISA fixed-disk adapter. Use absolute I/O port addresses.
 * A status read can advance the handshake.
 */
public interface PcDiskContext extends DeviceContext<Integer, Integer> {
    @Override
    default Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    default Class<Integer> getWriteType() {
        return Integer.class;
    }

    /**
     * Offer a pending transfer to DMA after a change in bus state.
     */
    void advance();

    /**
     * Get the material to map in the option-ROM area.
     *
     * @return independent copy of the validated ROM, or an empty array when absent
     */
    byte[] optionRom();
}
