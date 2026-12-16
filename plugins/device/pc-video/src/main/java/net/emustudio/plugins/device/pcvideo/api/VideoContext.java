/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * CGA or MDA video adapter connected to a PC address space. Use absolute I/O port addresses.
 * {@link #canRead(int)} and {@link #canWrite(int)} accept only the adapter's register range.
 */
public interface VideoContext extends DeviceContext<Integer, Integer> {
    @Override
    default Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    default Class<Integer> getWriteType() {
        return Integer.class;
    }

    /**
     * Get the adapter's display memory base.
     *
     * @return physical byte address
     */
    int memoryAddress();

    /**
     * Get the mapped display memory capacity.
     *
     * @return size in bytes
     */
    int memorySize();

    /**
     * Identify the adapter kind.
     *
     * @return true for MDA and false for CGA
     */
    boolean isMonochrome();

    /**
     * Set the motherboard's clock frequency before advancing the adapter.
     *
     * @param frequencyKhz positive input frequency in kHz
     */
    void setClockKhz(int frequencyKhz);

    /**
     * Advance raster time.
     *
     * @param cycles number of elapsed motherboard cycles
     */
    void advance(int cycles);
}
