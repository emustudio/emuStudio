/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * One programmable 8259A interrupt controller.
 * Address 0 accesses command/status, and address 1 accesses the mask. Access registers from the guest execution thread.
 */
public interface PicContext extends DeviceContext<Integer> {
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
     * Latch a rising edge on an interrupt input.
     *
     * @param irq input line, from 0 to 7
     */
    void raise(int irq);

    /**
     * Acknowledge the highest priority unmasked interrupt.
     *
     * @return interrupt vector, or {@code -1} when the CPU has no pending interrupt
     */
    int acknowledge();
}
