/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;

import java.util.function.IntPredicate;

/**
 * Extended CPU context for 8080 processor.
 */
public interface Context8080 extends CPUContext {

    /**
     * Attach a device into the CPU.
     *
     * @param port   CPU port where the device should be attached
     * @param device the device
     * @return true on success, false otherwise
     */
    boolean attachDevice(int port, DeviceContext<Integer, Integer> device);

    /**
     * Attach a device whose full I/O address is decoded separately for reads and writes.
     * A shared bus uses the predicates to determine whether the device responds.
     * A direct CPU connection attaches the device to its low-byte slot as usual.
     */
    default boolean attachDevice(int port, DeviceContext<Integer, Integer> device, IntPredicate reads, IntPredicate writes) {
        return attachDevice(port, device);
    }

    /**
     * Detach a device from the CPU.
     *
     * @param port the CPU port number which will be freed.
     */
    void detachDevice(int port);

    /**
     * Detach a device from its port. A shared bus can use the device to release only its attachment.
     */
    default void detachDevice(int port, DeviceContext<Integer, Integer> device) {
        detachDevice(port);
    }

    /**
     * Set CPU frequency in kHZ
     *
     * @param freq new frequency in kHZ
     */
    void setCPUFrequency(int freq);
}
