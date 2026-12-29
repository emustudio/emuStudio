/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ram;

import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.plugins.device.abstracttape.AbstractTapeContextImpl;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.emustudio.plugins.memory.ram.MemoryContextImpl;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamInstruction.Opcode;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamValue;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static net.emustudio.plugins.cpu.ram.CpuFixture.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CpuImplTest {
    private CpuFixture fixture;

    @Before
    public void setUp() throws Exception {
        fixture = new CpuFixture();
    }

    @Test
    public void testTapesAreFoundByIdAndConfigured() {
        assertEquals("Registers", fixture.storage.getTitle());
        assertEquals("Input tape", fixture.input.getTitle());
        assertEquals("Output tape", fixture.output.getTitle());
        assertFalse(fixture.storage.isHighlightHeadPosition());
        assertTrue(fixture.input.isEditable());
        assertFalse(fixture.output.isEditable());
        assertTrue(fixture.input.isLeftBounded());
    }

    @Test(expected = PluginInitializationException.class)
    public void testOneTapeCannotHaveTwoRoles() throws Exception {
        AbstractTapeContextImpl tape = new AbstractTapeContextImpl("tape");
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.getOrThrow(RamMemoryContext.class)).andReturn(new MemoryContextImpl()).anyTimes();
        expect(pool.getOrThrow(AbstractTapeContext.class, "storage")).andReturn(tape).anyTimes();
        expect(pool.getOrThrow(AbstractTapeContext.class, "input")).andReturn(new AbstractTapeContextImpl("in")).anyTimes();
        expect(pool.getOrThrow(AbstractTapeContext.class, "output")).andReturn(tape).anyTimes();
        replay(pool);

        new CpuImpl(0L, applicationApi(pool, new RecordingDebugging()), new NoSettings()).initialize();
    }

    @Test
    public void testDebuggerColumnsShowDecimalAddressesWithoutOpcodes() {
        assertEquals(List.of(
                Map.entry("Address", "dec(addr)"),
                Map.entry("Label", "label()"),
                Map.entry("Instruction", "instr()"),
                Map.entry("Comment", "comment()")
        ), fixture.debugging.columns);
        assertTrue(fixture.debugging.statusEntries.contains("Registers/R0=acc"));
    }

    @Test
    public void testSymbolsShowRegisters() throws Exception {
        fixture.load(List.of(), halt());
        fixture.setRegister(0, TapeSymbol.fromString("12"));
        fixture.setRegister(3, TapeSymbol.fromInt(-7));

        Symbol<?> acc = fixture.debugging.symbols.get("acc");
        Symbol<?> r = fixture.debugging.symbols.get("r");
        assertEquals("'12'", acc.getText());
        assertEquals("-7", r.getText(number(3)));
        assertEquals("", r.getText(number(4)));
    }

    @Test
    public void testSymbolsShowTapesAndKeepHeads() throws Exception {
        fixture.load(List.of(), halt());
        fixture.input.setSymbolAt(0, TapeSymbol.fromInt(-7));
        fixture.input.setSymbolAt(1, TapeSymbol.fromString("x"));
        fixture.input.moveRight();
        fixture.output.setSymbolAt(0, TapeSymbol.fromInt(5));

        Map<String, Symbol<?>> symbols = fixture.debugging.symbols;
        assertEquals("-7", symbols.get("input").getText(number(0)));
        assertEquals("x", symbols.get("input").getText(number(1)));
        assertEquals("", symbols.get("input").getText(number(2)));
        assertEquals("5", symbols.get("output").getText(number(0)));
        assertEquals(1, symbols.get("input_pos").getNumber());
        assertEquals(0, symbols.get("output_pos").getNumber());
        assertEquals(1, fixture.input.getHeadPosition());
    }

    @Test
    public void testResetWritesProgramInputToInputTape() throws Exception {
        fixture.input.setSymbolAt(5, TapeSymbol.fromInt(99));
        fixture.storage.setSymbolAt(1, TapeSymbol.fromInt(1));
        fixture.output.setSymbolAt(0, TapeSymbol.fromInt(1));

        fixture.load(List.of(RamValue.number(3), RamValue.string("x")), halt());

        assertEquals(2, fixture.input.getSize());
        assertEquals(TapeSymbol.fromInt(3), fixture.input.getSymbolAt(0).orElseThrow());
        assertEquals(TapeSymbol.fromString("x"), fixture.input.getSymbolAt(1).orElseThrow());
        assertTrue(fixture.storage.isEmpty());
        assertTrue(fixture.output.isEmpty());
    }

    @Test
    public void testResetKeepsInputTapeIfProgramHasNoInput() throws Exception {
        fixture.input.setSymbolAt(0, TapeSymbol.fromInt(42));
        fixture.input.moveRight();

        fixture.load(List.of(), halt());

        assertEquals(TapeSymbol.fromInt(42), fixture.input.getSymbolAt(0).orElseThrow());
        assertEquals(0, fixture.input.getHeadPosition());
    }

    @Test
    public void testReadDirectAndIndirect() throws Exception {
        fixture.load(List.of(RamValue.number(7), RamValue.string("abc")),
                direct(Opcode.READ, 1), indirect(Opcode.READ, 1), halt());

        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, fixture.cpu.step());
        assertEquals(TapeSymbol.fromInt(7), fixture.register(1));
        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, fixture.cpu.step());
        assertEquals(TapeSymbol.fromString("abc"), fixture.register(7));
        assertEquals(2, fixture.input.getHeadPosition());
        assertEquals(2, fixture.ip());
    }

    @Test
    public void testWriteConstantDirectAndIndirect() throws Exception {
        fixture.load(List.of(), constant(Opcode.WRITE, 5), direct(Opcode.WRITE, 1), indirect(Opcode.WRITE, 2), halt());
        fixture.setRegister(1, TapeSymbol.fromString("x"));
        fixture.setRegister(2, TapeSymbol.fromInt(1));

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(TapeSymbol.fromInt(5), fixture.outputAt(0));
        assertEquals(TapeSymbol.fromString("x"), fixture.outputAt(1));
        assertEquals(TapeSymbol.fromString("x"), fixture.outputAt(2));
        assertEquals(3, fixture.output.getHeadPosition());
        assertEquals(4, fixture.ip());
    }

    @Test
    public void testLoadAndStore() throws Exception {
        fixture.load(List.of(), constant(Opcode.LOAD, 9), direct(Opcode.STORE, 2), constant(Opcode.LOAD, 4),
                indirect(Opcode.STORE, 2), direct(Opcode.LOAD, 4), halt());

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(TapeSymbol.fromInt(9), fixture.register(2));
        assertEquals(TapeSymbol.fromInt(4), fixture.register(9));
        assertEquals(TapeSymbol.EMPTY, fixture.register(0));
    }

    @Test
    public void testArithmetic() throws Exception {
        fixture.load(List.of(), constant(Opcode.ADD, 10), direct(Opcode.SUB, 1), indirect(Opcode.MUL, 2),
                constant(Opcode.DIV, 4), halt());
        fixture.setRegister(1, TapeSymbol.fromInt(3));
        fixture.setRegister(2, TapeSymbol.fromInt(3));
        fixture.setRegister(3, TapeSymbol.fromInt(-6));

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(TapeSymbol.fromInt((10 - 3) * -6 / 4), fixture.register(0));
    }

    @Test
    public void testArithmeticWithTextStopsTheCpu() throws Exception {
        fixture.load(List.of(), direct(Opcode.ADD, 1), halt());
        fixture.setRegister(1, TapeSymbol.fromString("text"));

        assertEquals(CPU.RunState.STATE_STOPPED_BAD_INSTR, fixture.cpu.step());
        assertEquals(0, fixture.ip());
    }

    @Test
    public void testDivisionByZeroStopsTheCpu() throws Exception {
        fixture.load(List.of(), constant(Opcode.LOAD, 1), constant(Opcode.DIV, 0), halt());

        assertEquals(CPU.RunState.STATE_STOPPED_BAD_INSTR, fixture.cpu.run());
        assertEquals(1, fixture.ip());
    }

    @Test
    public void testJumps() throws Exception {
        fixture.load(List.of(),
                jump(Opcode.JZ, 2),            // 0: R0 is empty
                halt(),                         // 1
                constant(Opcode.LOAD, 1),       // 2
                jump(Opcode.JZ, 1),             // 3: not taken
                jump(Opcode.JGTZ, 6),           // 4: taken
                halt(),                         // 5
                constant(Opcode.SUB, 1),        // 6
                jump(Opcode.JGTZ, 1),           // 7: not taken
                jump(Opcode.JMP, 10),           // 8
                halt(),                         // 9
                halt());                        // 10

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());
        assertEquals(11, fixture.ip());
    }

    @Test
    public void testJumpsTestTextForEmptiness() throws Exception {
        fixture.load(List.of(),
                direct(Opcode.LOAD, 1),         // 0: text
                jump(Opcode.JZ, 6),             // 1: not taken
                jump(Opcode.JGTZ, 6),           // 2: not taken
                direct(Opcode.LOAD, 2),         // 3: empty
                jump(Opcode.JZ, 7),             // 4: taken
                halt(),                         // 5
                halt(),                         // 6
                halt());                        // 7
        fixture.setRegister(1, TapeSymbol.fromString("5.5"));

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());
        assertEquals(8, fixture.ip());
    }

    @Test
    public void testEmptyCellIsBadInstruction() throws Exception {
        fixture.load(List.of(), jump(Opcode.JMP, 5));

        assertEquals(CPU.RunState.STATE_STOPPED_BAD_INSTR, fixture.cpu.run());
        assertEquals(5, fixture.ip());
    }

    @Test
    public void testTransfersAreReportedWithTapeIds() throws Exception {
        fixture.load(List.of(RamValue.number(8)), direct(Opcode.READ, 2), direct(Opcode.WRITE, 2), halt());
        Transfers transfers = new Transfers();
        fixture.cpu.setStepObserver(transfers);

        fixture.cpu.step();
        fixture.cpu.step();

        assertEquals(List.of(
                "input input[0]=8",
                "output storage[2]=8",
                "input storage[2]=8",
                "output output[0]=8"
        ), transfers.transfers);
    }

    @Test
    public void testFactorial() throws Exception {
        // the factorial example: R2 = R1!, written to the output
        fixture.load(List.of(RamValue.number(5)), List.of(new RamLabel(6, "ok"), new RamLabel(8, "loop"),
                        new RamLabel(15, "exit")),
                direct(Opcode.READ, 1),        // 0
                direct(Opcode.LOAD, 1),        // 1
                jump(Opcode.JGTZ, 6),          // 2
                constant(Opcode.LOAD, 1),      // 3
                direct(Opcode.STORE, 2),       // 4
                jump(Opcode.JMP, 15),          // 5
                direct(Opcode.LOAD, 1),        // 6 ok
                direct(Opcode.STORE, 2),       // 7
                constant(Opcode.SUB, 1),       // 8 loop
                jump(Opcode.JZ, 15),           // 9
                direct(Opcode.STORE, 1),       // 10
                direct(Opcode.MUL, 2),         // 11
                direct(Opcode.STORE, 2),       // 12
                direct(Opcode.LOAD, 1),        // 13
                jump(Opcode.JMP, 8),           // 14
                direct(Opcode.WRITE, 2),       // 15 exit
                halt());                       // 16

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());
        assertEquals(TapeSymbol.fromInt(120), fixture.outputAt(0));
    }

    @Test
    public void testDecoder() throws Exception {
        fixture.load(List.of(), constant(Opcode.LOAD, 5), jump(Opcode.JMP, 0), halt());

        assertEquals("load =5", fixture.context.getDecoder().decode(0).getText());
        assertEquals("jmp l0", fixture.context.getDecoder().decode(1).getText());
        assertEquals(1, fixture.context.getDecoder().decode(2).getLength());
    }

    @Test(expected = InvalidInstructionException.class)
    public void testDecoderRejectsEmptyCell() throws Exception {
        fixture.load(List.of(), halt());
        fixture.context.getDecoder().decode(1);
    }

    private static RamInstruction halt() {
        return RamInstruction.halt();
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
