/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.StepView;
import org.junit.Test;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static net.emustudio.application.emulation.debugger.DebuggerTestMachine.activeRecording;
import static net.emustudio.application.emulation.debugger.DebuggerTestMachine.recordedEvents;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class LiveDebuggingTest {
    @Test
    public void memoryValueWatchesNeedOnlyInstructionCaptureUnlessRecording() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            assertEquals(Debugging.Capture.INSTRUCTION, machine.captureMode.get());

            session.update(() -> session.editWatches(expressions -> expressions.add("mem[0]")));
            assertEquals("0", session.watchValues().get("mem[0]").text);
            assertEquals(Debugging.Capture.INSTRUCTION, machine.captureMode.get());

            session.update(() -> session.startRecording(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 2, null)));
            assertEquals(Debugging.Capture.FULL, machine.captureMode.get());

            session.update(() -> session.stopRecording());
            assertEquals(Debugging.Capture.INSTRUCTION, machine.captureMode.get());
        }
    }

    @Test
    public void recordedHistoryHasNoHiddenByteLimit() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        // The summary exceeds the recording file's text limit; memory recording keeps it anyway.
        String text = "x".repeat(65536);
        StepView view = new TestSteps("test", StepView.AccessFormat.BYTE)
                .symbol("Value", text, text)
                .build(text + "x", "wide", OptionalInt.of(0));
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.update(() -> session.startRecording(new InstructionRecording.Options(InstructionRecording.Mode.FIRST, 1000, null)));

            for (int i = 0; i < 1001; i++)
                session.afterStep(new Debugging.Step(true, Optional.empty(), OptionalInt.empty(), Optional.of(view)));

            List<InstructionRecording.Event> retained = recordedEvents(session);
            assertEquals(1000, retained.size());
            assertEquals(1000L, retained.get(retained.size() - 1).sequence);
            assertTrue(activeRecording(session).isComplete());
        }
    }

    @Test
    public void watchesAreNotEvaluatedWhileRunning() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.update(() -> session.editWatches(expressions -> expressions.add("A")));
            assertEquals("0", session.watchValues().get("A").text);
            verify(machine.debug).observe(any(), eq(Debugging.Capture.INSTRUCTION));

            machine.state(CPU.RunState.STATE_RUNNING);
            session.update(() -> machine.values.put("A", 7L));
            session.update(() -> {
            });

            assertEquals("0", session.watchValues().get("A").text);
            machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            assertEquals("7", session.watchValues().get("A").text);
        }
    }

    @Test
    public void memoryValueWatchUpdatesAfterCompletedStep() throws Exception {
        byte[] memory = {17};
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{memory}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.update(() -> session.editWatches(expressions -> expressions.add("mem[0x0000]")));
            assertEquals("17", session.watchValues().get("mem[0x0000]").text);
            when(machine.cpu.step()).thenAnswer(call -> {
                session.beforeStep();
                memory[0] = 42;
                session.afterStep(new Debugging.Step(true, Optional.empty(), OptionalInt.empty(), Optional.empty()));
                return CPU.RunState.STATE_STOPPED_BREAK;
            });

            machineExecution.step().get(2, TimeUnit.SECONDS);

            assertEquals("42", session.watchValues().get("mem[0x0000]").text);
            assertTrue(session.watchValues().get("mem[0x0000]").changed);
            assertEquals(Debugging.Capture.INSTRUCTION, machine.captureMode.get());
        }
    }

    @Test
    public void pausedWatchShowsValueFromCompletedFastStep() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.update(() -> session.editWatches(expressions -> expressions.add("A")));
            when(machine.cpu.step()).thenAnswer(call -> {
                session.beforeStep();
                machine.values.put("A", 7L);
                session.afterStep(new Debugging.Step(true, Optional.empty(), OptionalInt.empty(), Optional.empty()));
                return CPU.RunState.STATE_STOPPED_BREAK;
            });

            machineExecution.step().get(2, TimeUnit.SECONDS);

            assertEquals("7", session.watchValues().get("A").text);
            assertTrue(session.watchValues().get("A").changed);
        }
    }

    @Test
    public void newExecutionClearsPriorWatchChangeIndication() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.update(() -> session.editWatches(expressions -> expressions.add("A")));
            session.update(() -> machine.values.put("A", 7L));
            assertTrue(session.watchValues().get("A").changed);

            machine.state(CPU.RunState.STATE_RUNNING);

            assertFalse(session.watchValues().get("A").changed);
            machine.state(CPU.RunState.STATE_STOPPED_BREAK);
        }
    }

    @Test
    public void unrelatedUpdatesDoNotReactivateFailedWatch() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.update(() -> session.editWatches(expressions -> expressions.add("1 / A")));
            assertTrue(session.watchErrors().containsKey("1 / A"));

            session.update(() -> machine.values.put("A", 1L));
            session.update(() -> {
            });

            assertTrue(session.watchErrors().containsKey("1 / A"));
            assertFalse(session.watchValues().containsKey("1 / A"));
        }
    }

    @Test
    public void watchChangeIndicatorSurvivesRefreshAndUnrelatedRuleEdits() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.update(() -> session.editWatches(expressions -> expressions.add("A")));
            assertFalse(session.watchValues().get("A").changed);

            session.update(() -> machine.values.put("A", 7L));
            session.setBreakpoint(0, true);
            session.update(() -> {
            });

            assertEquals("7", session.watchValues().get("A").text);
            assertTrue(session.watchValues().get("A").changed);
        }
    }

    @Test
    public void manualStepExecutesPastBreakpointAfterBoundaryEdit() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        java.util.concurrent.atomic.AtomicInteger executed = new java.util.concurrent.atomic.AtomicInteger();
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.setBreakpoint(0, true);
            when(machine.cpu.step()).thenAnswer(call -> {
                session.editMachine(() -> machine.values.put("A", 9L));
                if (!machine.beforeStep(0)) executed.incrementAndGet();
                return CPU.RunState.STATE_STOPPED_BREAK;
            });

            machineExecution.step().get(2, TimeUnit.SECONDS);

            assertEquals(1, executed.get());
            assertEquals(9L, ((Number) machine.values.get("A")).longValue());
        }
    }

    @Test
    public void liveChangesApplyOnCallingThreadWithoutPauseOrRestart() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            machine.state(CPU.RunState.STATE_RUNNING);
            AtomicReference<String> thread = new AtomicReference<>();

            session.update(() -> {
                thread.set(Thread.currentThread().getName());
                machine.values.put("A", 7L);
                session.editWatches(expressions -> expressions.add("A"));
            });
            AtomicReference<Debugging.Value> displayed = new AtomicReference<>();
            session.update(() -> displayed.set(machine.debug.compile("A").display()));

            assertEquals(Thread.currentThread().getName(), thread.get());
            assertEquals("7", displayed.get().text);
            assertEquals(CPU.RunState.STATE_RUNNING, machineExecution.getRunState());
            verify(machine.cpu, times(1)).execute();
            verify(machine.cpu, never()).step();
            machine.state(CPU.RunState.STATE_STOPPED_BREAK);
        }
    }

    @Test
    public void correctionReplacesInvalidWatchAndClearsItsDiagnostic() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.update(() -> session.editWatches(expressions -> expressions.add("unknown")));
            session.afterStep(new Debugging.Step(true, Optional.empty(), OptionalInt.empty(), Optional.empty()));
            assertTrue(session.watchErrors().containsKey("unknown"));

            session.update(() -> session.config.setWatches(List.of("A + 1")));
            session.afterStep(new Debugging.Step(true, Optional.empty(), OptionalInt.empty(), Optional.empty()));

            assertTrue(session.watchErrors().isEmpty());
            assertEquals("1", session.watchValues().get("A + 1").text);
        }
    }

    @Test
    public void directMachineEditDoesNotChangeBreakpointContinuation() throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][]{{0}}, 1);
        try (DebuggerSession session = machine.session(null);
             net.emustudio.application.emulation.EmulationController machineExecution = machine.execution) {
            session.setBreakpoint(0, true);
            assertTrue(machine.beforeStep(0));

            machine.values.put("A", 9L);

            assertFalse(machine.beforeStep(0));
            assertEquals(9L, machine.values.get("A"));
        }
    }

}
