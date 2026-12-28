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
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.plugin.cpu.CPU;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static net.emustudio.plugins.cpu.ssem.CpuFixture.instruction;
import static org.junit.Assert.*;

public class CpuImplTest {
    private static final int JMP = 0;
    private static final int LDN = 2;
    private static final int STO = 3;
    private static final int SUB = 4;
    private static final int STP = 7;

    private final CpuFixture fixture = new CpuFixture();
    private final CpuImpl cpu = fixture.cpu;

    public CpuImplTest() throws Exception {
    }

    @Test
    public void testVersionIsFromTheBuild() {
        assertFalse(cpu.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testResetGoesToTheGivenInstruction() {
        cpu.reset(4 * 7);
        assertEquals(4 * 7, fixture.context.getInstructionLocation());

        cpu.reset(0);
        assertEquals(0, fixture.context.getInstructionLocation());
    }

    @Test
    public void testAddition() {
        // The program of the old emulator test: the sum of lines 29 and 30 appears in line 31
        fixture.setLines(
                0,
                instruction(LDN, 29), // A = -X
                instruction(SUB, 30), // A = -X - Y
                instruction(STO, 31), // store -Sum
                instruction(LDN, 31), // A = -(-Sum)
                instruction(STO, 31), // store Sum
                instruction(STP, 0)
        );
        fixture.setLine(29, 5);
        fixture.setLine(30, 3);

        cpu.reset(4);
        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, cpu.run());

        assertEquals(8, fixture.getLine(31));
        assertEquals(8, cpu.getAccumulator());
        assertEquals(4 * 7, fixture.context.getInstructionLocation());
    }

    @Test(timeout = 5000)
    public void testEndlessLoopStopsTheCpuAtTheJump() {
        // Each line is "JMP 0", and line 0 contains 0, so the second instruction jumps to itself
        cpu.reset(0);

        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, cpu.run());
        assertEquals(4, fixture.context.getInstructionLocation());
    }

    @Test
    public void testInstructionAfterTheLastLineIsTheFirstLine() {
        fixture.setLine(31, instruction(LDN, 5));
        fixture.setLine(5, -9);

        cpu.reset(4 * 31);
        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, cpu.step());

        assertEquals(9, cpu.getAccumulator());
        assertEquals(0, fixture.context.getInstructionLocation());
    }

    @Test
    public void testDecoderOfTheContextDisassemblesTheMemory() throws Exception {
        fixture.setLine(1, instruction(STO, 22));

        assertEquals("STO 22", fixture.context.getDecoder().decode(4).getText());
    }

    @Test
    public void testSymbolsShowRegistersAndMemory() {
        Map<String, Symbol<?>> symbols = fixture.debugging.symbols;
        fixture.setLines(0, instruction(LDN, 3), 0, 0x7FFFFFFF);

        cpu.reset(4);
        cpu.step();

        assertEquals(0x80000001L, symbols.get("acc").getNumber());
        assertEquals(1, symbols.get("ci").getNumber());
        assertEquals(instruction(LDN, 3), symbols.get("pi").getNumber());
        assertEquals(0x7FFFFFFFL, symbols.get("line").getNumber(new Arguments(3)));
    }

    @Test
    public void testDebuggerHasLineAfterAddressAndTheDefaultColumns() {
        List<Map.Entry<String, String>> expected = new ArrayList<>(Debugging.DEFAULT_DEBUG_COLUMNS);
        expected.add(1, Map.entry("Line", "dec(addr / 4)"));

        assertEquals(expected, fixture.debugging.columns);
    }

    private static final class Arguments implements Symbol.Arguments {
        private final long[] numbers;

        Arguments(long... numbers) {
            this.numbers = numbers;
        }

        @Override
        public long number(int index) {
            return numbers[index];
        }

        @Override
        public String text(int index) {
            throw new IndexOutOfBoundsException();
        }
    }
}
