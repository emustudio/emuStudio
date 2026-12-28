/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma.api;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;

/**
 * Four 8-bit DMA channels with external four-bit page registers. Addresses 0 to 15 select registers.
 * A status read clears the terminal count bits.
 */
public interface DmaContext extends DeviceContext<Integer> {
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
     * Set the high address bits held outside the DMA controller.
     *
     * @param channel DMA channel, from 0 to 3
     * @param page    high four bits of the 20-bit physical address
     */
    void setPage(int channel, int page);

    /**
     * Check whether the controller can accept a transfer on this channel.
     *
     * @param channel DMA channel, from 0 to 3
     * @return true if the controller is enabled and the channel unmasked
     */
    boolean isEnabled(int channel);

    /**
     * Request a device transfer. The controller advances each byte while it owns the bus
     * and calls completion after the final byte or terminal count.
     *
     * @param channel    DMA channel, from 0 to 3
     * @param memory     CPU-visible physical memory
     * @param buffer     device bytes to send or receive
     * @param toMemory   true for device-to-memory transfer
     * @param completion receives the number of bytes transferred and whether terminal count ended the transfer
     * @return false if the channel already has a request or its programmed direction does not match
     */
    boolean transfer(int channel, MemoryContext<Byte> memory, byte[] buffer, boolean toMemory, Completion completion);

    /**
     * Withdraw the device request without invoking its completion callback.
     *
     * @param channel DMA channel, from 0 to 3
     */
    void cancelTransfer(int channel);

    /**
     * Latch a refresh request on the refresh-only channel used by the PC/XT.
     *
     * @param requests number of refresh requests on DMA channel 0
     */
    void refresh(int requests);

    /**
     * Get the controller's bus request.
     *
     * @return true when it needs or continues to own the bus
     */
    boolean isBusRequested();

    /**
     * Advance the DMA controller one clock with the bus granted.
     */
    void grantBusCycle();

    /**
     * Notify the controller that the CPU has resumed after a single-transfer grant.
     */
    void releaseBus();

    /**
     * Endpoint for a device waiting for the end of a transfer.
     */
    interface Completion extends Context {
        /**
         * @param bytes         number of bytes transferred
         * @param terminalCount true if the channel reached terminal count on the last byte, which a device sees as
         *                      its TC input; false if the device buffer ended first
         */
        void transferCompleted(int bytes, boolean terminalCount);
    }
}
