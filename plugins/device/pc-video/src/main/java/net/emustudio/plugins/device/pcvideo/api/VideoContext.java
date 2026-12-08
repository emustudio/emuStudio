/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.awt.image.BufferedImage;

/**
 * CGA or MDA video adapter connected to a PC address space. Use absolute I/O port addresses.
 */
public interface VideoContext extends DeviceContext<Integer, Integer> {
    @Override default Class<Integer> getReadType() { return Integer.class; }
    @Override default Class<Integer> getWriteType() { return Integer.class; }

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
     * Test whether the adapter decodes a port.
     *
     * @param port absolute I/O port
     * @return true if the port is in the adapter's register range
     */
    boolean accepts(int port);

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

    /**
     * Render a snapshot of the current display.
     *
     * @return new RGB image of the visible frame
     */
    BufferedImage image();
}
