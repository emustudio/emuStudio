/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
