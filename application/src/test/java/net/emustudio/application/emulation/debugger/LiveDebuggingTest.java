/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.plugin.debugger.ValueView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_RUNNING;
import static net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_STOPPED_BREAK;
import static net.emustudio.emulib.plugin.debugger.Debugging.Capture.INSTRUCTION;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class LiveDebuggingTest {
    private final byte[] memory = {0};
    private DebuggerTestMachine machine;
    private DebuggerSession session;

    @Before
    public void openSession() throws Exception {
        machine = new DebuggerTestMachine(new byte[][] {memory}, 1);
        session = machine.session(null);
    }

    @After
    public void closeSession() {
        machine.execution.close();
    }

    @Test
    public void watchesAreEvaluatedOnlyWhileTheCpuIsStopped() throws Exception {
        watch("A");
        machine.state(STATE_RUNNING);

        session.update(() -> machine.values.put("A", 7L));
        session.update(() -> { });
        String whileRunning = session.watchValues().get("A").text;
        machine.state(STATE_STOPPED_BREAK);

        assertEquals("0", whileRunning);
        assertEquals("7", session.watchValues().get("A").text);
    }

    @Test
    public void completedStepShowsChangedMemoryAndRegisterWatches() throws Exception {
        memory[0] = 17;
        watch("mem[0x0000]");
        watch("A");
        String memoryBeforeStep = session.watchValues().get("mem[0x0000]").text;
        when(machine.cpu.step()).thenAnswer(call -> {
            session.beforeStep();
            memory[0] = 42;
            machine.values.put("A", 7L);
            session.afterStep(true, Optional.empty(), OptionalInt.empty(), Optional.empty());
            return STATE_STOPPED_BREAK;
        });

        machine.execution.step().get(2, TimeUnit.SECONDS);

        ValueView memoryWatch = session.watchValues().get("mem[0x0000]");
        ValueView registerWatch = session.watchValues().get("A");
        assertEquals("17", memoryBeforeStep);
        assertEquals("42", memoryWatch.text);
        assertTrue(memoryWatch.changed);
        assertEquals("7", registerWatch.text);
        assertTrue(registerWatch.changed);
        assertEquals(INSTRUCTION, machine.captureMode.get());
    }

    @Test
    public void watchChangeIndicatorSurvivesRefreshAndBreakpointEditsUntilExecutionStarts() throws Exception {
        watch("A");
        boolean changedInitially = session.watchValues().get("A").changed;

        session.update(() -> machine.values.put("A", 7L));
        session.setBreakpoint(0, true);
        session.update(() -> { });

        assertFalse(changedInitially);
        assertEquals("7", session.watchValues().get("A").text);
        assertTrue(session.watchValues().get("A").changed);

        machine.state(STATE_RUNNING);

        assertFalse(session.watchValues().get("A").changed);
    }

    @Test
    public void failedWatchStaysFailedUntilTheWatchListIsCorrected() throws Exception {
        watch("1 / A");
        boolean failedInitially = session.watchErrors().containsKey("1 / A");

        session.update(() -> machine.values.put("A", 1L));
        session.update(() -> { });

        assertTrue(failedInitially);
        assertTrue(session.watchErrors().containsKey("1 / A"));
        assertFalse(session.watchValues().containsKey("1 / A"));

        session.update(() -> session.config.setWatches(List.of("A + 1")));

        assertTrue(session.watchErrors().isEmpty());
        assertEquals("2", session.watchValues().get("A + 1").text);
    }

    @Test
    public void liveChangesWhileRunningApplyOnTheCallingThreadWithoutPausing() throws Exception {
        machine.state(STATE_RUNNING);
        AtomicReference<String> changeThread = new AtomicReference<>();

        session.update(() -> {
            changeThread.set(Thread.currentThread().getName());
            session.editWatches(watches -> watches.add("A"));
        });

        assertEquals(Thread.currentThread().getName(), changeThread.get());
        assertEquals(List.of("A"), session.config.getWatches());
        assertEquals(STATE_RUNNING, machine.execution.getRunState());
        assertThrows(IllegalStateException.class, session::requirePaused);
        verify(machine.cpu, times(1)).execute();
        verify(machine.cpu, never()).step();
    }

    @Test
    public void resumingFromTheHitBreakpointRunsItUntilAMachineEditRearmsIt() throws Exception {
        session.setBreakpoint(0, true);
        List<Boolean> stops = new ArrayList<>();

        stops.add(machine.beforeStep(0));
        stops.add(machine.beforeStep(0));
        stops.add(machine.beforeStep(0));
        session.editMachine(() -> machine.values.put("A", 9L));
        stops.add(machine.beforeStep(0));

        assertEquals(List.of(
                true,  // hit
                false, // resumed past the hit breakpoint
                true,  // next visit
                true   // machine edit at the hit breakpoint
        ), stops);
    }

    private void watch(String expression) {
        session.update(() -> session.editWatches(watches -> watches.add(expression)));
    }
}
