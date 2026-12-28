/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem.suite;

import net.emustudio.cpu.testsuite.CpuRunner;
import net.emustudio.cpu.testsuite.memory.MemoryStub;
import net.emustudio.plugins.cpu.ssem.CpuAccess;
import net.emustudio.plugins.cpu.ssem.CpuImpl;

import java.util.List;

public class CpuRunnerImpl extends CpuRunner<CpuImpl> {
    public static final int REG_A = 0;

    public CpuRunnerImpl(CpuImpl cpu, MemoryStub<?> memoryStub) {
        super(cpu, memoryStub);
    }

    @Override
    public int getPC() {
        return CpuAccess.getInstructionLocation(cpu);
    }

    @Override
    public int getSP() {
        return 0;
    }

    @Override
    public List<Integer> getRegisters() {
        return List.of(CpuAccess.getAccumulator(cpu));
    }

    @Override
    public void setRegister(int register, int value) {
        if (register != REG_A) {
            throw new IllegalArgumentException("SSEM has only the register A, not " + register);
        }
        CpuAccess.setAccumulator(cpu, value);
    }

    @Override
    public void setFlags(int mask) {
        if (mask != 0) {
            throw new UnsupportedOperationException("SSEM has no flags");
        }
    }

    @Override
    public int getFlags() {
        return 0;
    }
}
