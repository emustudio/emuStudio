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
package net.emustudio.plugins.cpu.rasp;

import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.plugins.device.abstracttape.AbstractTapeContextImpl;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.emustudio.plugins.memory.rasp.MemoryContextImpl;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static net.emustudio.plugins.cpu.rasp.CpuFixture.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CpuImplTest {
    private static final int READ = 1;
    private static final int WRITE_CONSTANT = 2;
    private static final int WRITE = 3;
    private static final int LOAD_CONSTANT = 4;
    private static final int LOAD = 5;
    private static final int STORE = 6;
    private static final int ADD_CONSTANT = 7;
    private static final int ADD = 8;
    private static final int SUB_CONSTANT = 9;
    private static final int SUB = 10;
    private static final int MUL_CONSTANT = 11;
    private static final int MUL = 12;
    private static final int DIV_CONSTANT = 13;
    private static final int DIV = 14;
    private static final int JMP = 15;
    private static final int JZ = 16;
    private static final int JGTZ = 17;
    private static final int HALT = 18;

    // The factorial example, from the address 5
    private static final int[] FACTORIAL = {
            LOAD_CONSTANT, 1, STORE, 2, STORE, 3, READ, 1, LOAD, 1, JGTZ, 19, JMP, 37,
            LOAD, 3, SUB, 1, JZ, 37, LOAD, 3, ADD_CONSTANT, 1, STORE, 3, MUL, 2, STORE, 2, JMP, 19,
            WRITE, 2, HALT
    };

    private CpuFixture fixture;

    @Before
    public void setUp() throws Exception {
        fixture = new CpuFixture();
    }

    @Test
    public void testTapesAreFoundByIdAndConfigured() {
        assertEquals("Input tape", fixture.input.getTitle());
        assertEquals("Output tape", fixture.output.getTitle());
        assertTrue(fixture.input.isEditable());
        assertFalse(fixture.output.isEditable());
        assertEquals(Set.of(TapeSymbol.Type.NUMBER), fixture.input.getAcceptedTypes());
        assertEquals(Set.of(TapeSymbol.Type.NUMBER), fixture.output.getAcceptedTypes());
    }

    @Test(expected = PluginInitializationException.class)
    public void testOneTapeCannotHaveTwoRoles() throws Exception {
        AbstractTapeContextImpl tape = new AbstractTapeContextImpl("tape");
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.getOrThrow(RaspMemoryContext.class)).andReturn(new MemoryContextImpl()).anyTimes();
        expect(pool.getOrThrow(AbstractTapeContext.class, "input")).andReturn(tape).anyTimes();
        expect(pool.getOrThrow(AbstractTapeContext.class, "output")).andReturn(tape).anyTimes();
        replay(pool);

        new CpuImpl(0L, applicationApi(pool, new RecordingDebugging()), new NoSettings()).initialize();
    }

    @Test
    public void testDebuggerColumnsShowDecimalAddressesAndCells() {
        assertEquals(List.of(
                Map.entry("Address", "dec(addr)"),
                Map.entry("Label", "label()"),
                Map.entry("Instruction", "instr()"),
                Map.entry("Cells", "cells(addr)"),
                Map.entry("Comment", "comment()")
        ), fixture.debugging.columns);
        assertTrue(fixture.debugging.statusEntries.contains("Registers/R0=sdec(acc, 32)"));
    }

    @Test
    public void testSymbols() {
        fixture.load(2, LOAD, 7, HALT, 0, 0, -5);
        fixture.memory.write(0, -3);

        assertEquals(-3, (int) fixture.debugging.symbols.get("acc").getNumber());
        assertEquals(-5, (int) fixture.debugging.symbols.get("mem").getNumber(number(7)));
        assertEquals("5 7", fixture.debugging.symbols.get("cells").getText(number(2)));
        assertEquals("18", fixture.debugging.symbols.get("cells").getText(number(4)));
        assertEquals("-5", fixture.debugging.symbols.get("cells").getText(number(7)));
    }

    @Test
    public void testResetWritesProgramInputToInputTape() {
        fixture.input.setSymbolAt(4, TapeSymbol.fromInt(99));
        fixture.output.setSymbolAt(0, TapeSymbol.fromInt(1));

        fixture.load(List.of(3, 4), List.of(), 0, HALT);

        assertEquals(2, fixture.input.getSize());
        assertEquals(TapeSymbol.fromInt(4), fixture.input.getSymbolAt(1).orElseThrow());
        assertTrue(fixture.output.isEmpty());
    }

    @Test
    public void testResetKeepsInputTapeIfProgramHasNoInput() {
        fixture.input.setSymbolAt(0, TapeSymbol.fromInt(42));
        fixture.input.moveRight();

        fixture.load(0, HALT);

        assertEquals(TapeSymbol.fromInt(42), fixture.input.getSymbolAt(0).orElseThrow());
        assertEquals(0, fixture.input.getHeadPosition());
    }

    @Test
    public void testReadAndWrite() {
        fixture.load(List.of(7), List.of(), 10, READ, 3, WRITE, 3, WRITE_CONSTANT, -2, READ, 4, WRITE, 4, HALT);

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(7, (int) fixture.memory.read(3));
        assertEquals(0, (int) fixture.memory.read(4));
        assertEquals(TapeSymbol.fromInt(7), fixture.outputAt(0));
        assertEquals(TapeSymbol.fromInt(-2), fixture.outputAt(1));
        assertEquals(TapeSymbol.fromInt(0), fixture.outputAt(2));
        assertEquals(21, fixture.ip());
    }

    @Test
    public void testLoadAndStore() {
        fixture.load(10, LOAD_CONSTANT, 6, STORE, 1, LOAD, 10, STORE, 2, HALT);

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(6, (int) fixture.memory.read(1));
        assertEquals(LOAD_CONSTANT, (int) fixture.memory.read(2));
    }

    @Test
    public void testArithmetic() {
        fixture.load(10, ADD_CONSTANT, 20, SUB, 1, MUL_CONSTANT, -3, DIV, 2, ADD, 2, SUB_CONSTANT, 1, MUL, 2,
                DIV_CONSTANT, 2, HALT);
        fixture.memory.write(1, 2);
        fixture.memory.write(2, 4);

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(((((20 - 2) * -3 / 4) + 4 - 1) * 4) / 2, (int) fixture.memory.read(0));
    }

    @Test
    public void testDivisionByZeroStopsTheCpu() {
        fixture.load(10, LOAD_CONSTANT, 1, DIV, 1, HALT);

        assertEquals(CPU.RunState.STATE_STOPPED_BAD_INSTR, fixture.cpu.run());
        assertEquals(12, fixture.ip());
    }

    @Test
    public void testJumps() {
        fixture.load(10,
                JZ, 14,             // 10: taken, R0 = 0
                HALT,               // 12
                HALT,               // 13
                LOAD_CONSTANT, 1,   // 14
                JZ, 12,             // 16: not taken
                JGTZ, 22,           // 18: taken
                HALT,               // 20
                HALT,               // 21
                SUB_CONSTANT, 1,    // 22
                JGTZ, 12,           // 24: not taken
                JMP, 30,            // 26
                HALT,               // 28
                HALT,               // 29
                HALT);              // 30

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());
        assertEquals(31, fixture.ip());
    }

    @Test
    public void testUnknownOperationCodeIsBadInstruction() {
        fixture.load(10, 19);

        assertEquals(CPU.RunState.STATE_STOPPED_BAD_INSTR, fixture.cpu.step());
        assertEquals(10, fixture.ip());
    }

    @Test
    public void testTransfersAreReportedWithTapeIds() {
        fixture.load(List.of(8), List.of(), 10, READ, 1, WRITE, 1, HALT);
        Transfers transfers = new Transfers();
        fixture.cpu.setStepObserver(transfers);

        fixture.cpu.step();
        fixture.cpu.step();

        assertEquals(List.of("input input[0]=8", "output output[0]=8"), transfers.transfers);
    }

    @Test
    public void testFactorialOfFiveIsWrittenToOutputTape() {
        fixture.input.setSymbolAt(0, TapeSymbol.fromInt(5));
        fixture.load(5, FACTORIAL);

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(1, fixture.output.getSize());
        assertEquals(TapeSymbol.fromInt(120), fixture.outputAt(0));
    }

    @Test
    public void testFactorialOfZeroIsOne() {
        fixture.input.setSymbolAt(0, TapeSymbol.fromInt(0));
        fixture.load(5, FACTORIAL);

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(TapeSymbol.fromInt(1), fixture.outputAt(0));
    }

    @Test
    public void testDecoder() throws Exception {
        fixture.load(List.of(), List.of(new RaspLabel(19, "ok")), 5, FACTORIAL);

        assertEquals("load =1", fixture.context.getDecoder().decode(5).getText());
        assertEquals("store 2", fixture.context.getDecoder().decode(7).getText());
        assertEquals("jgtz ok", fixture.context.getDecoder().decode(15).getText());
        assertEquals("jmp 37", fixture.context.getDecoder().decode(17).getText());
        assertEquals(2, fixture.context.getDecoder().decode(17).getLength());
        assertEquals("halt", fixture.context.getDecoder().decode(39).getText());
        assertEquals(1, fixture.context.getDecoder().decode(39).getLength());
    }

    @Test(expected = InvalidInstructionException.class)
    public void testDecoderRejectsUnknownCode() throws Exception {
        fixture.load(5, FACTORIAL);
        fixture.context.getDecoder().decode(0);
    }

    private static Symbol.Arguments number(long value) {
        return new Symbol.Arguments() {
            @Override
            public long number(int index) {
                return value;
            }

            @Override
            public String text(int index) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
