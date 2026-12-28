/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.cpu.testsuite.Generator;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.plugins.cpu.ssem.suite.CpuRunnerImpl;
import net.emustudio.plugins.cpu.ssem.suite.CpuVerifierImpl;
import net.emustudio.plugins.cpu.ssem.suite.IntegerTestBuilder;
import org.junit.Before;
import org.junit.Test;

import static net.emustudio.plugins.cpu.ssem.suite.IntegerTestBuilder.signed;

public class InstructionsTest {
    private static final int JMP = 0;
    private static final int JRP = 1;
    private static final int LDN = 2;
    private static final int STO = 3;
    private static final int SUB = 4;
    private static final int CMP = 6;
    private static final int STP = 7;
    private static final int LINE = 30;

    private CpuRunnerImpl cpuRunner;
    private IntegerTestBuilder test;

    @Before
    public void setUp() throws Exception {
        CpuFixture fixture = new CpuFixture();
        cpuRunner = new CpuRunnerImpl(fixture.cpu, fixture.memory);
        test = new IntegerTestBuilder(cpuRunner, new CpuVerifierImpl(fixture.cpu, fixture.memory));
    }

    @Test
    public void testLDN() {
        Generator.forSome16bitBinary(test
                .secondIsLine(LINE)
                .verifyAccumulator(context -> -signed(context.second))
                .verifyNextLine(context -> 1)
                .runInstruction(LDN, LINE));
    }

    @Test
    public void testSUB() {
        Generator.forSome16bitBinary(test
                .firstIsAccumulator()
                .secondIsLine(LINE)
                .verifyAccumulator(context -> signed(context.first) - signed(context.second))
                .runInstruction(SUB, LINE));
    }

    @Test
    public void testSUBOverflows() {
        Generator.forGivenOperandsAndSingleRun(0x8000, 1, test
                .firstIsAccumulator()
                .secondIsLine(LINE)
                .verifyAccumulator(context -> -0x8000 - 1)
                .runInstruction(SUB, LINE));
    }

    @Test
    public void testSTO() {
        Generator.forSome16bitUnary(test
                .firstIsAccumulator()
                .verifyLine(LINE, context -> signed(context.first))
                .verifyAccumulator(context -> signed(context.first))
                .runInstruction(STO, LINE));
    }

    @Test
    public void testCMPSkipsNextInstructionIfAccumulatorIsNegative() {
        Generator.forSome16bitUnary(test
                .firstIsAccumulator()
                .verifyNextLine(context -> signed(context.first) < 0 ? 2 : 1)
                .runInstruction(CMP, 0));
    }

    @Test
    public void testJMPGoesAfterTheLineInOperand() {
        Generator.forSome16bitBinary(test
                .secondIsLine(LINE)
                .verifyNextLine(context -> (signed(context.second) + 1) & 31)
                .runInstruction(JMP, LINE));
    }

    @Test
    public void testJRPAddsOperandToCI() {
        // CI is 0 during the instruction
        Generator.forSome16bitBinary(test
                .secondIsLine(LINE)
                .verifyNextLine(context -> (signed(context.second) + 1) & 31)
                .runInstruction(JRP, LINE));
    }

    @Test
    public void testSTP() {
        cpuRunner.expectRunState(CPU.RunState.STATE_STOPPED_NORMAL);
        Generator.forGivenOperandsAndSingleRun(0, test
                .verifyNextLine(context -> 1)
                .runInstruction(STP, 0));
    }

    @Test
    public void testFunctionFiveIsNotInstruction() {
        cpuRunner.expectRunState(CPU.RunState.STATE_STOPPED_BAD_INSTR);
        Generator.forGivenOperandsAndSingleRun(0, test.runInstruction(5, 0));
    }
}
