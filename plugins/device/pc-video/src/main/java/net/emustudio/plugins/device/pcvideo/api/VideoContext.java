/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * CGA or MDA video adapter connected to a PC address space. Positions of {@code read()} and {@code write()}
 * are absolute I/O port addresses; {@link #decodesPort(int)} tells which of them belong to the adapter.
 */
public interface VideoContext extends DeviceContext<Integer> {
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

    /**
     * Determines if the adapter answers at an I/O port.
     *
     * @param port absolute I/O port address
     * @return true if the port belongs to the adapter
     */
    boolean decodesPort(int port);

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

    /**
     * Get the delay of a display memory access which starts now.
     *
     * @return number of wait states of the CPU
     */
    int memoryWaitStates();

    /**
     * The CPU or DMA read or wrote a byte of the display memory. It can disturb the picture.
     *
     * @param value the byte
     */
    void memoryAccessed(int value);
}
