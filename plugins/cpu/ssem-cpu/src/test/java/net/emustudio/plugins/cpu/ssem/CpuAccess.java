/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

/**
 * Registers of the CPU for tests in other packages.
 */
public final class CpuAccess {

    private CpuAccess() {
    }

    public static int getAccumulator(CpuImpl cpu) {
        return cpu.getAccumulator();
    }

    public static void setAccumulator(CpuImpl cpu, int value) {
        cpu.setAccumulator(value);
    }

    public static int getInstructionLocation(CpuImpl cpu) {
        return cpu.getInstructionLocation();
    }
}
