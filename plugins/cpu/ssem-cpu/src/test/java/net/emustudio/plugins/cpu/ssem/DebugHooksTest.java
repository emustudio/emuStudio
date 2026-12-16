/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.StepView;
import org.junit.Test;

import java.util.*;
import java.util.stream.Collectors;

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
    public void watchesDecodeSignedWordsBySsemLineNumber() {
        ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
        memory.setMemory(new short[128]);
        memory.write(12, new Byte[]{(byte) 0xF8, 6, 0, 0}, 4); // STO 31 at line 3.
        memory.write(16, new Byte[]{0x78, 1, 0, 0}, 4); // SUB 30 at line 4.
        memory.write(120, (byte) 0xC0); // Line 30 holds 3.
        EmulatorEngine engine = new EmulatorEngine(memory);
        Debugging.Expression watch = engine.debugger.compile("line[31]");
        Debugging.Expression operand = engine.debugger.compile("operand[PC / 4]");
        assertEquals("0", watch.display().text);

        engine.reset(8);
        engine.Acc.set(-8);
        assertEquals("31", operand.display().text);
        engine.step();

        var value = watch.display();
        assertEquals("-8", value.text);
        assertTrue(value.changed);
        Map<String, String> formats = value.formats.stream().collect(Collectors.toMap(format -> format.label, format -> format.text));
        assertEquals("-8", formats.get("Decimal"));
        assertEquals("0xFFFFFFF8", formats.get("Hexadecimal"));
        assertEquals("1111 1111 1111 1111 1111 1111 1111 1000", formats.get("Binary"));
        assertEquals("0001 1111 1111 1111 1111 1111 1111 1111", formats.get("CRT order"));
        assertEquals("30", operand.display().text);
        assertTrue(engine.debugger.compile("line[operand[PC / 4]] == 3").test());
        assertTrue(engine.debugger.compile("line[30] == 3 && mem[31] == 0 && mem32be[124] == 0x1FFFFFFF").test());
    }

    @Test
    public void lineWatchesRejectOutOfRangeLineNumbers() {
        ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
        memory.setMemory(new short[128]);
        EmulatorEngine engine = new EmulatorEngine(memory);

        assertThrows(IllegalArgumentException.class, () -> engine.debugger.compile("line[-1]").display());
        assertThrows(IllegalArgumentException.class, () -> engine.debugger.compile("line[32]").display());
        assertThrows(IllegalArgumentException.class, () -> engine.debugger.compile("operand[32]").display());
    }

    @Test
    public void reusedSnapshotsKeepEarlierValuesAndSupportNewBindings() {
        MachineDebugging debug = new MachineDebugging("ssem", null, address -> net.emustudio.emulib.plugin.cpu.DecodedInstruction.of(address, 1, "step", "00"));
        java.util.concurrent.atomic.AtomicLong value = new java.util.concurrent.atomic.AtomicLong(Long.MIN_VALUE);
        debug.register("CUSTOM", value::get);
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
        debug.end(true, 1);
        debug.register("ADDED", () -> 42);
        assertTrue(debug.begin(0));
        value.set(0);
        debug.end(true, 1);

        assertNotNull(events.get(0).packed());
        assertEquals(Long.valueOf(Long.MIN_VALUE), state(events.get(0), "CUSTOM", true));
        assertEquals(Long.valueOf(Long.MAX_VALUE), state(events.get(0), "CUSTOM", false));
        assertEquals(Long.valueOf(Long.MAX_VALUE), state(events.get(1), "CUSTOM", true));
        assertEquals(Long.valueOf(0), state(events.get(1), "CUSTOM", false));
        assertEquals(Long.valueOf(42), state(events.get(1), "ADDED", false));
        assertTrue(debug.compile("CUSTOM == 0").test());
    }

    @Test
    public void lightObservationReportsActualConditionalSkipWithoutFullCapture() {
        ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
        memory.setMemory(new short[128]);
        memory.write(1, (byte) 3);
        EmulatorEngine engine = new EmulatorEngine(memory);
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
                assertEquals(0, instruction.orElseThrow().address());
                assertEquals(4, instruction.orElseThrow().length());
                assertTrue(capture.isEmpty());
                nextAddresses.add(nextAddress.orElseThrow());
                return false;
            }
        }, Debugging.Capture.INSTRUCTION);
        engine.reset(-4);
        engine.Acc.set(-1);

        engine.step();
        engine.reset(-4);
        engine.step();

        assertEquals(List.of(8, 4), nextAddresses);
    }

    @Test
    public void runChecksApplicationBreakpointAtNextInstructionAddress() {
        ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
        memory.setMemory(new short[128]);
        memory.write(1, (byte) 3);
        memory.write(5, (byte) 3);
        EmulatorEngine engine = new EmulatorEngine(memory);
        engine.reset(-4);
        engine.debugger.observe(new Debugging.Observer() {
            @Override
            public boolean beforeStep() {
                int address = engine.CI.get() + 4;
                return address == 8;
            }

            @Override
            public boolean afterStep(boolean completed, java.util.Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction, java.util.OptionalInt nextAddress, java.util.Optional<StepView> capture) {
                return false;
            }
        }, Debugging.Capture.FULL);

        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, engine.run());

        assertEquals(4, engine.CI.get());
        assertEquals(0, engine.Acc.get());
    }

    @Test
    public void recordsActualFetchAddressAndRegistersDuringRun() {
        ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
        memory.setMemory(new short[128]);
        memory.write(1, (byte) 3); // CMP skips the following instruction when ACC is negative.
        memory.write(9, (byte) 7); // STP at byte address 8.
        EmulatorEngine engine = new EmulatorEngine(memory);
        engine.reset(-4);
        engine.Acc.set(-1);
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
        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, engine.run());
        assertEquals(2, events.size());
        assertEquals(0, events.get(0).programLocation.orElseThrow());
        assertEquals(8, events.get(1).programLocation.orElseThrow());
        assertTrue(events.get(0).summary.toLowerCase().contains("cmp"));
        assertFalse(encoding(events.get(0)).isBlank());
        assertEquals(Long.valueOf(0xffffffffL), state(events.get(0), "ACC", true));
        assertEquals(Long.valueOf(8), state(events.get(0), "PC", false));
        assertTrue(events.get(0).rows.stream().filter(row -> row.group.equals("Memory")).anyMatch(a -> !a.label.equals("Write @0000")));
    }

    @Test
    public void stopBeforeInstructionLeavesCiAndAccumulatorUntouched() {
        ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
        memory.setMemory(new short[128]);
        EmulatorEngine engine = new EmulatorEngine(memory);
        engine.reset(-4);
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
        assertEquals(-4, engine.CI.get());
        assertEquals(0, engine.Acc.get());
    }

    @Test
    public void repeatedAddressUsesCurrentCodeAfterMutationAndReset() {
        ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
        memory.setMemory(new short[128]);
        memory.write(1, (byte) 3); // CMP.
        EmulatorEngine engine = new EmulatorEngine(memory);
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
        engine.reset(-4);
        engine.step();
        memory.write(1, (byte) 7); // Replace same address with STP.
        engine.reset(-4);
        engine.step();
        assertTrue(events.get(0).summary.toLowerCase().contains("cmp"));
        assertTrue(events.get(1).summary.toLowerCase().contains("stp"));
        assertNotEquals(encoding(events.get(0)), encoding(events.get(1)));
    }

    @Test
    public void haltResultSurvivesDebuggerStopAfterInstruction() {
        ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
        memory.setMemory(new short[128]);
        memory.write(1, (byte) 7);
        EmulatorEngine engine = new EmulatorEngine(memory);
        engine.reset(-4);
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

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, engine.run());
        assertEquals(0, engine.CI.get());
    }
}
