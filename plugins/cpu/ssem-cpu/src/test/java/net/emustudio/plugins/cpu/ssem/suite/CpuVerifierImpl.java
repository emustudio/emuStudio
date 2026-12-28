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

import net.emustudio.cpu.testsuite.CpuVerifier;
import net.emustudio.cpu.testsuite.memory.MemoryStub;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.plugins.cpu.ssem.CpuAccess;
import net.emustudio.plugins.cpu.ssem.CpuImpl;

import static org.junit.Assert.assertEquals;

public class CpuVerifierImpl extends CpuVerifier {
    private final CpuImpl cpu;

    public CpuVerifierImpl(CpuImpl cpu, MemoryStub<?> memoryStub) {
        super(memoryStub);
        this.cpu = cpu;
    }

    public void checkAccumulator(int expected) {
        assertEquals("A", expected, CpuAccess.getAccumulator(cpu));
    }

    public void checkLine(int line, int expected) {
        Number[] word = memoryStub.read(line * 4, 4);
        assertEquals("Line " + line, expected, Numbers.readInt(word, memoryStub.getWordReadingStrategy()));
    }

    public void checkNextLine(int expected) {
        assertEquals("Next line", expected, CpuAccess.getInstructionLocation(cpu) / 4);
    }

    @Override
    public void checkFlags(int mask) {
        throw new UnsupportedOperationException("SSEM has no flags");
    }

    @Override
    public void checkNotFlags(int mask) {
        throw new UnsupportedOperationException("SSEM has no flags");
    }
}
