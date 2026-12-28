/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * Three independent counters on an Intel 8253. The motherboard supplies input ticks.
 * Addresses 0 to 2 select counters. Address 3 selects the control register and reads as 0xff.
 */
public interface PitContext extends DeviceContext<Integer> {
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
     * Advance a channel by the specified number of input clocks.
     *
     * @param channel timer channel, from 0 to 2
     * @param ticks   elapsed input clocks
     * @return number of terminal events during the interval
     */
    int advance(int channel, int ticks);

    /**
     * Drive the gate input of a counter.
     *
     * @param channel timer channel, from 0 to 2
     * @param high    true for a high gate signal
     */
    void gate(int channel, boolean high);

    /**
     * Sample the output without advancing the counter.
     *
     * @param channel timer channel, from 0 to 2
     * @return true for a high output
     */
    boolean output(int channel);
}
