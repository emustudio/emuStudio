/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080.api;

import net.emustudio.emulib.plugin.Context;

/** Allows a connected device to change the CPU's target clock. */
@FunctionalInterface
public interface CpuClockControl extends Context {
    @Override
    default String getName() {
        return "CPU clock control";
    }

    /**
     * Sets the target frequency in kHz. The execution loop uses it on the next run.
     *
     * @param frequency positive frequency in kHz
     * @throws IllegalArgumentException if the frequency is zero or negative
     */
    void setCPUFrequency(int frequency);
}
