/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;

/** Four 8-bit DMA channels with external four-bit page registers. */
public interface DmaContext extends DeviceContext<Byte> {
    /** Reads a byte from the command/status register. */
    @Override default Byte readData() { return (byte) read(8); }

    /** Writes a byte to the command/status register. */
    @Override default void writeData(Byte value) { write(8, value & 0xff); }

    @Override default Class<Byte> getDataType() { return Byte.class; }

    /**
     * Read an 8237A register. Reading status clears its terminal count bits.
     * @param register offset from the DMA base, from 0 to 15
     * @return unsigned byte
     */
    int read(int register);
    /**
     * Program an 8237A register.
     * @param register offset from the DMA base, from 0 to 15
     * @param value unsigned byte
     */
    void write(int register, int value);
    /**
     * Set the high address bits held outside the DMA controller.
     * @param channel DMA channel, from 0 to 3
     * @param page high four bits of the 20-bit physical address
     */
    void setPage(int channel, int page);
    /**
     * Check whether the controller can accept a transfer on this channel.
     * @param channel DMA channel, from 0 to 3
     * @return true if the controller is enabled and the channel unmasked
     */
    boolean isEnabled(int channel);
    /**
     * Transfer up to one programmed block, advancing the address and terminal count.
     * @param channel DMA channel, from 0 to 3
     * @param memory CPU-visible physical memory
     * @param buffer device bytes to send or receive
     * @param toMemory true for device-to-memory transfer
     * @return bytes transferred, or zero when disabled or programmed in the opposite direction
     */
    int transfer(int channel, MemoryContext<Byte> memory, byte[] buffer, boolean toMemory);
    /**
     * Clock the refresh-only channel used by the PC/XT.
     * @param requests number of refresh requests on DMA channel 0
     */
    void refresh(int requests);
}
