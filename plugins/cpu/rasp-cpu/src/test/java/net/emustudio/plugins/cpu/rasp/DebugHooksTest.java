/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.rasp;


import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static net.emustudio.programs.RaspOpcodes.HALT;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DebugHooksTest {
    private static String encoding(net.emustudio.emulib.plugin.debugger.StepView event) {
        return event.rows.stream().filter(row -> row.group.equals("Instruction") && row.label.equals("Encoding")).findFirst().orElseThrow().after;
    }

    private static Long state(net.emustudio.emulib.plugin.debugger.StepView event, String name, boolean before) {
        net.emustudio.emulib.plugin.debugger.ViewRow row = event.rows.stream()
                .filter(value -> value.group.equals("State") && value.label.equals(name)).findFirst().orElseThrow();
        return Long.valueOf(before ? row.before : row.after);
    }

    @Test
    public void decimalAccessLabelsPreservePaddingSignsAndLargeAddresses() {
        MachineDebugging debug = new MachineDebugging("RASP",
                address -> net.emustudio.emulib.plugin.cpu.DecodedInstruction.of(address, 1, "step", "0"));
        List<String> labels = new ArrayList<>();
        debug.observe(new Debugging.Observer() {
            @Override
            public boolean beforeStep() {
                return false;
            }

            @Override
            public boolean afterStep(boolean completed,
                                     Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction,
                                     OptionalInt nextAddress, Optional<StepView> capture) {
                capture.orElseThrow().rows.stream().filter(row -> row.group.equals("Memory"))
                        .forEach(row -> labels.add(row.label));
                return false;
            }
        }, Debugging.Capture.FULL);
        for (int address : new int[]{0, 9, 10, 999, 1000, 65536, -1, -12, Integer.MIN_VALUE}) {
            assertTrue(debug.begin(0));
            debug.access(address, 42, true);
            debug.end(true, 1);
        }
        assertEquals(List.of("Write @0000", "Write @0009", "Write @0010", "Write @0999",
                "Write @1000", "Write @65536", "Write @-001", "Write @-012", "Write @-2147483648"), labels);
    }

    @Test
    public void reusedSnapshotsKeepEarlierValuesAndSupportNewBindings() {
        MachineDebugging debug = new MachineDebugging("rasp", address -> net.emustudio.emulib.plugin.cpu.DecodedInstruction.of(address, 1, "step", "00"));
        java.util.concurrent.atomic.AtomicLong value = new java.util.concurrent.atomic.AtomicLong(Long.MIN_VALUE);
        debug.register("CUSTOM", value::get);
        java.util.concurrent.atomic.AtomicReference<Object> symbol = new java.util.concurrent.atomic.AtomicReference<>(List.of("before"));
        debug.inspect("SYMBOL", symbol::get);
        List<StepView> events = new ArrayList<>();
        debug.observe(new Debugging.Observer() {
            @Override
            public boolean beforeStep() {
                return false;
            }

            @Override
            public boolean afterStep(boolean completed,
                                     Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction,
                                     OptionalInt nextAddress, Optional<StepView> capture) {
                events.add(capture.orElseThrow());
                return false;
            }
        }, Debugging.Capture.FULL);
        assertTrue(debug.begin(0));
        value.set(Long.MAX_VALUE);
        symbol.set("after");
        debug.end(true, 1);
        debug.register("ADDED", () -> 42);
        assertTrue(debug.begin(0));
        value.set(0);
        symbol.set("last");
        debug.end(true, 1);

        assertNotNull(events.get(0).packed());
        assertEquals(Long.valueOf(Long.MIN_VALUE), state(events.get(0), "CUSTOM", true));
        assertEquals(Long.valueOf(Long.MAX_VALUE), state(events.get(0), "CUSTOM", false));
        assertEquals(Long.valueOf(Long.MAX_VALUE), state(events.get(1), "CUSTOM", true));
        assertEquals(Long.valueOf(0), state(events.get(1), "CUSTOM", false));
        assertEquals(Long.valueOf(42), state(events.get(1), "ADDED", false));
        assertTrue(debug.compile("CUSTOM == 0").test());
        net.emustudio.emulib.plugin.debugger.ViewRow first = events.get(0).rows.stream()
                .filter(row -> row.label.equals("SYMBOL")).findFirst().orElseThrow();
        assertEquals("[before]", first.before);
        assertEquals("after", first.after);
        assertTrue(debug.compile("SYMBOL == \"last\"").test());
    }

    @Test
    public void lightObservationCapturesIntegerInstructionAndActualNextAddress() throws Exception {
        MemoryStub memory = new MemoryStub();
        memory.write(5, 4);
        memory.write(6, -300);
        AbstractTapeContext input = createNiceMock(AbstractTapeContext.class);
        AbstractTapeContext output = createNiceMock(AbstractTapeContext.class);
        replay(input, output);
        EmulatorEngine engine = new EmulatorEngine(memory, input, output);
        engine.IP.set(5);
        List<Integer> nextAddresses = new ArrayList<>();
        engine.debugger.observe(new Debugging.Observer() {
            @Override
            public boolean beforeStep() {
                return false;
            }

            @Override
            public boolean afterStep(boolean completed,
                                     Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction,
                                     OptionalInt nextAddress, Optional<StepView> capture) {
                assertTrue(completed);
                assertEquals(5, instruction.orElseThrow().address());
                assertEquals(2, instruction.orElseThrow().length());
                assertTrue(instruction.orElseThrow().mnemonic().contains("-300"));
                assertTrue(capture.isEmpty());
                nextAddresses.add(nextAddress.orElseThrow());
                return false;
            }
        }, Debugging.Capture.INSTRUCTION);

        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, engine.step());

        assertEquals(List.of(7), nextAddresses);
    }

    @Test
    public void recordsIntegerWordsAndPreservesNegativeValues() throws Exception {
        MemoryStub memory = new MemoryStub();
        memory.write(0, 0);
        memory.write(5, 4); // LOAD constant
        memory.write(6, -300);
        memory.write(7, HALT);
        AbstractTapeContext input = createNiceMock(AbstractTapeContext.class);
        AbstractTapeContext output = createNiceMock(AbstractTapeContext.class);
        expect(input.readData(anyInt())).andStubReturn(java.util.Optional.of(new net.emustudio.plugins.device.abstracttape.api.TapeSymbol(-12)));
        expect(output.readData(anyInt())).andStubReturn(java.util.Optional.empty());
        replay(input, output);
        EmulatorEngine engine = new EmulatorEngine(memory, input, output);
        engine.IP.set(5);
        List<StepView> events = new ArrayList<>();
        engine.debugger.observe(new Debugging.Observer() {
            @Override
            public boolean afterStep(boolean completed, java.util.Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction, java.util.OptionalInt nextAddress, java.util.Optional<StepView> capture) {
                StepView event = capture.orElseThrow();
                events.add(event);
                return false;
            }

            @Override
            public boolean beforeStep() {
                return false;
            }
        }, Debugging.Capture.FULL);
        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, engine.step());
        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, engine.step());
        assertEquals(2, events.size());
        assertTrue(engine.debugger.compile("INPUT == -12").test());
        assertTrue(events.get(0).rows.stream().anyMatch(row -> row.label.equals("Read @0006") && row.after.equals("-300")));
        assertTrue(events.get(0).rows.stream().anyMatch(row -> row.label.equals("Write @0000") && row.after.equals("-300")));
        assertEquals(5, events.get(0).programLocation.orElseThrow());
        assertTrue(encoding(events.get(0)).contains(Integer.toHexString(-300)));
        assertTrue(events.get(0).summary.contains("-300"));
        assertEquals(Long.valueOf(-300), state(events.get(0), "ACC", false));
        assertTrue(events.get(0).rows.stream().filter(row -> row.group.equals("Memory")).anyMatch(a -> a.label.equals("Write @0000") && Long.parseLong(a.after) == -300));
        assertTrue(events.get(0).rows.stream().filter(row -> row.group.equals("Memory")).anyMatch(a -> a.label.equals("Read @0006") && Long.parseLong(a.after) == -300));
    }

    @Test
    public void refusedInstructionDoesNotFetchOrAdvance() throws Exception {
        MemoryStub memory = new MemoryStub();
        memory.write(0, HALT);
        AbstractTapeContext input = createNiceMock(AbstractTapeContext.class);
        AbstractTapeContext output = createNiceMock(AbstractTapeContext.class);
        expect(input.readData(anyInt())).andStubReturn(java.util.Optional.empty());
        expect(output.readData(anyInt())).andStubReturn(java.util.Optional.empty());
        replay(input, output);
        EmulatorEngine engine = new EmulatorEngine(memory, input, output);
        engine.debugger.observe(new Debugging.Observer() {
            @Override
            public boolean beforeStep() {
                return true;
            }

            @Override
            public boolean afterStep(boolean completed, java.util.Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction, java.util.OptionalInt nextAddress, java.util.Optional<StepView> capture) {
                return false;
            }
        }, Debugging.Capture.FULL);
        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, engine.step());
        assertEquals(0, engine.IP.get());
        assertTrue(engine.debugStopped);
    }

    @Test
    public void haltResultSurvivesDebuggerStopAfterInstruction() throws Exception {
        MemoryStub memory = new MemoryStub();
        memory.write(0, HALT);
        AbstractTapeContext input = createNiceMock(AbstractTapeContext.class);
        AbstractTapeContext output = createNiceMock(AbstractTapeContext.class);
        expect(input.readData(anyInt())).andStubReturn(java.util.Optional.empty());
        expect(output.readData(anyInt())).andStubReturn(java.util.Optional.empty());
        replay(input, output);
        EmulatorEngine engine = new EmulatorEngine(memory, input, output);
        engine.debugger.observe(new Debugging.Observer() {
            @Override
            public boolean afterStep(boolean completed, java.util.Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction, java.util.OptionalInt nextAddress, java.util.Optional<StepView> capture) {
                StepView event = capture.orElseThrow();
                return true;
            }

            @Override
            public boolean beforeStep() {
                return false;
            }
        }, Debugging.Capture.FULL);

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, engine.step());
        assertFalse(engine.debugStopped);
    }

    @Test
    public void invalidInstructionSurvivesDebuggerStopAfterInstruction() throws Exception {
        MemoryStub memory = new MemoryStub();
        memory.write(0, 99);
        AbstractTapeContext input = createNiceMock(AbstractTapeContext.class);
        AbstractTapeContext output = createNiceMock(AbstractTapeContext.class);
        expect(input.readData(anyInt())).andStubReturn(java.util.Optional.empty());
        expect(output.readData(anyInt())).andStubReturn(java.util.Optional.empty());
        replay(input, output);
        EmulatorEngine engine = new EmulatorEngine(memory, input, output);
        engine.debugger.observe(new Debugging.Observer() {
            @Override
            public boolean afterStep(boolean completed, java.util.Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction, java.util.OptionalInt nextAddress, java.util.Optional<StepView> capture) {
                StepView event = capture.orElseThrow();
                return true;
            }

            @Override
            public boolean beforeStep() {
                return false;
            }
        }, Debugging.Capture.FULL);

        assertEquals(CPU.RunState.STATE_STOPPED_BAD_INSTR, engine.step());
        assertFalse(engine.debugStopped);
    }
}
