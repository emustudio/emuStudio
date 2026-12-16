/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;


/**
 * Execution snapshots for isolated memory formatting and action tests.
 */
public final class TestCPUContext extends AbstractCPUContext {
    private TestCPUContext() {
    }

    public static CPUContext create() {
        return new TestCPUContext();
    }

    @Override
    public String getName() {
        return "Test CPU";
    }

    @Override
    public boolean isPassedCyclesSupported() {
        return false;
    }
}
