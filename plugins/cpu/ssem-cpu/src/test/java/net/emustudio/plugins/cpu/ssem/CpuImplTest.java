/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static net.emustudio.plugins.cpu.ssem.CpuFixture.instruction;
import static org.easymock.EasyMock.*;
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

    @Test
    public void testOnlyReadOfTheOperandIsReported() {
        fixture.setLines(0, instruction(LDN, 29));
        fixture.setLine(29, 5);
        StepObserver observer = createStrictMock(StepObserver.class);
        observer.beforeStep(4);
        observer.read(4 * 29, (byte) 0xA0); // the lowest bit is on the left
        observer.read(4 * 29 + 1, (byte) 0);
        observer.read(4 * 29 + 2, (byte) 0);
        observer.read(4 * 29 + 3, (byte) 0);
        observer.afterStep(eq(8), anyLong(), eq(CPU.RunState.STATE_RUNNING));
        replay(observer);

        cpu.reset(4);
        cpu.setStepObserver(observer);
        cpu.step();

        verify(observer);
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

        assertEquals(-0x7FFFFFFF, symbols.get("acc").getNumber());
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
