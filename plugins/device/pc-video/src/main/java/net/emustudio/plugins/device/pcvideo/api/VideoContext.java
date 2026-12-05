/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.awt.image.BufferedImage;
import java.awt.event.FocusListener;
import java.awt.event.KeyListener;

/** CGA or MDA video adapter connected to a PC address space. */
public interface VideoContext extends DeviceContext<Byte> {
    /** Reads the adapter status byte. */
    @Override default Byte readData() { return (byte) read(isMonochrome() ? 0x3ba : 0x3da); }

    /** Writes the adapter mode control byte. */
    @Override default void writeData(Byte value) { write(isMonochrome() ? 0x3b8 : 0x3d8, value & 0xff); }

    @Override default Class<Byte> getDataType() { return Byte.class; }

    /**
     * Get the adapter's display memory base.
     * @return physical byte address
     */
    int memoryAddress();
    /**
     * Get the mapped display memory capacity.
     * @return size in bytes
     */
    int memorySize();
    /**
     * Identify the adapter kind.
     * @return true for MDA and false for CGA
     */
    boolean isMonochrome();
    /**
     * Test whether the adapter decodes a port.
     * @param port absolute I/O port
     * @return true if the port is in the adapter's register range
     */
    boolean accepts(int port);
    /**
     * Read a display controller register.
     * @param port absolute I/O port
     * @return unsigned byte
     */
    int read(int port);
    /**
     * Write a display controller register.
     * @param port absolute I/O port
     * @param value unsigned byte
     */
    void write(int port, int value);
    /**
     * Set the motherboard's clock frequency before advancing the adapter.
     * @param frequencyKhz positive input frequency in kHz
     */
    void setClockKhz(int frequencyKhz);
    /**
     * Advance raster time.
     * @param cycles number of elapsed motherboard cycles
     */
    void advance(int cycles);
    /**
     * Render a snapshot of the current display.
     * @return new RGB image of the visible frame
     */
    BufferedImage image();
    /**
     * Connect host keyboard and focus callbacks before the display window opens.
     * @param keyboard listener for host key events, or null to disconnect
     * @param focus listener for focus events, or null to disconnect
     */
    void setKeyboard(KeyListener keyboard, FocusListener focus);
}
