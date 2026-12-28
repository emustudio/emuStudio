/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
