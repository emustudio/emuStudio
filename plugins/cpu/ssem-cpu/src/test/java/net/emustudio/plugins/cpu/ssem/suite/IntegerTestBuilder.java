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

import net.emustudio.cpu.testsuite.RunnerContext;
import net.emustudio.cpu.testsuite.TestBuilder;
import net.emustudio.cpu.testsuite.TestRunner;
import net.emustudio.emulib.number.Numbers;

import java.util.function.Function;

/**
 * Builds tests of SSEM instructions. Operands are 16-bit numbers; they are sign-extended to 32 bits, so that negative
 * numbers are tested too.
 */
public class IntegerTestBuilder extends TestBuilder<Integer, IntegerTestBuilder, CpuRunnerImpl, CpuVerifierImpl> {

    public IntegerTestBuilder(CpuRunnerImpl cpuRunner, CpuVerifierImpl cpuVerifier) {
        super(cpuRunner, cpuVerifier);
    }

    public static int signed(int operand) {
        return (short) operand;
    }

    public IntegerTestBuilder firstIsAccumulator() {
        runner.injectFirst((tmpRunner, operand) -> tmpRunner.setRegister(CpuRunnerImpl.REG_A, signed(operand)));
        return this;
    }

    public IntegerTestBuilder secondIsLine(int line) {
        runner.injectSecond((tmpRunner, operand) -> writeLine(tmpRunner, line, signed(operand)));
        return this;
    }

    public IntegerTestBuilder verifyAccumulator(Function<RunnerContext<Integer>, Integer> expected) {
        runner.verifyAfterTest(context -> cpuVerifier.checkAccumulator(expected.apply(context)));
        return this;
    }

    public IntegerTestBuilder verifyLine(int line, Function<RunnerContext<Integer>, Integer> expected) {
        runner.verifyAfterTest(context -> cpuVerifier.checkLine(line, expected.apply(context)));
        return this;
    }

    public IntegerTestBuilder verifyNextLine(Function<RunnerContext<Integer>, Integer> expected) {
        runner.verifyAfterTest(context -> cpuVerifier.checkNextLine(expected.apply(context)));
        return this;
    }

    /**
     * Executes the instruction in line 0.
     *
     * @param function function of the instruction
     * @param line     line of the operand
     * @return test runner
     */
    public TestRunner<CpuRunnerImpl, Integer> runInstruction(int function, int line) {
        Byte[] bytes = new Byte[4];
        Numbers.writeInt((function << 13) | line, bytes, cpuRunner.getWordReadingStrategy());
        int[] opcodes = new int[4];
        for (int i = 0; i < opcodes.length; i++) {
            opcodes[i] = bytes[i] & 0xFF;
        }
        return run(opcodes);
    }

    private static void writeLine(CpuRunnerImpl cpuRunner, int line, int value) {
        Byte[] bytes = new Byte[4];
        Numbers.writeInt(value, bytes, cpuRunner.getWordReadingStrategy());
        for (int i = 0; i < bytes.length; i++) {
            cpuRunner.setByte(line * 4 + i, bytes[i] & 0xFF);
        }
    }
}
