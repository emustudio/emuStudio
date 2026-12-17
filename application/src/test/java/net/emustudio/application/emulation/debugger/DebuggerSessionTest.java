/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.io.IoUtils;
import com.electronwill.nightconfig.core.io.WritingException;
import net.emustudio.application.TestCpu;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.DebuggingSupport;
import net.emustudio.emulib.plugin.debugger.ExecutedBlock;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.emulib.plugin.debugger.ViewRow;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.mockCpu;
import static net.emustudio.application.emulation.debugger.DebuggerTestMachine.activeRecording;
import static net.emustudio.application.emulation.debugger.DebuggerTestMachine.recordedEvents;
import static net.emustudio.application.emulation.debugger.InstructionRecording.Mode.FIRST;
import static net.emustudio.application.emulation.debugger.InstructionRecording.Mode.LAST;
import static net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_RUNNING;
import static net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_STOPPED_BREAK;
import static net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_STOPPED_NORMAL;
import static net.emustudio.emulib.plugin.debugger.Debugging.Capture.FULL;
import static net.emustudio.emulib.plugin.debugger.Debugging.Capture.INSTRUCTION;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class DebuggerSessionTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private final List<DebuggerTestMachine> machines = new ArrayList<>();

    @After
    public void closeMachines() {
        machines.stream().map(machine -> machine.execution).filter(Objects::nonNull)
                .forEach(EmulationController::close);
    }

    @Test
    public void batchingAndFullCaptureFollowBreakpointsAndActiveRecording() throws Exception {
        DebuggerTestMachine machine = machine(8);
        DebuggerSession session = machine.session(null);
        List<String> observations = new ArrayList<>();

        observations.add(observation(machine, session));
        session.update(() -> session.editWatches(watches -> watches.add("mem[0]")));
        observations.add(observation(machine, session));
        session.setBreakpoint(3, true);
        observations.add(observation(machine, session));
        session.setBreakpoint(3, false);
        session.startRecording(options(LAST, 2));
        observations.add(observation(machine, session));
        session.setRecordingPaused(true);
        observations.add(observation(machine, session));
        session.setRecordingPaused(false);
        observations.add(observation(machine, session));
        session.stopRecording();
        observations.add(observation(machine, session));
        startFileRecording(session, file("batch.emutrace"));
        observations.add(observation(machine, session));
        session.stopRecording();
        observations.add(observation(machine, session));

        assertEquals(List.of(
                "INSTRUCTION batched",   // new session
                "INSTRUCTION batched",   // memory watch
                "INSTRUCTION unbatched", // breakpoint
                "FULL unbatched",        // recording
                "INSTRUCTION batched",   // paused recording
                "FULL unbatched",        // resumed recording
                "INSTRUCTION batched",   // stopped recording
                "FULL unbatched",        // file recording
                "INSTRUCTION batched"    // stopped file recording
        ), observations);
        assertEquals("0", session.watchValues().get("mem[0]").text);
    }

    @Test
    public void batchedBlocksExtendTheFlowAndRecordingStartsAfterTheAuthorizedBlock() throws Exception {
        DebuggerTestMachine machine = machine(8);
        DebuggerSession session = machine.session(null);
        StepView captured = addressInstruction(1, 2);
        machine.state(STATE_RUNNING);

        session.afterBlock(block(0));
        session.startRecording(options(LAST, 2));

        assertEquals(INSTRUCTION, machine.captureMode.get());

        // Full capture starts after the block that was already authorized.
        session.afterBlock(block(1));

        assertEquals(FULL, machine.captureMode.get());
        assertTrue(recordedEvents(session).isEmpty());

        session.afterStep(true, Optional.of(nop(2)), OptionalInt.of(3), Optional.of(captured));

        assertEquals(List.of(0, 1, 2), session.flow.instructionsBefore(3, 8));
        assertEquals(List.of(captured), views(session));
    }

    @Test
    public void breakpointEditsAndCpuFailureNeverRebindTheInstructionObservation() throws Exception {
        DebuggerTestMachine machine = machine(8);
        DebuggerSession session = machine.session(null);
        IllegalStateException failure = new IllegalStateException("CPU failed");
        machine.state(STATE_RUNNING);

        machine.observedStep(nop(0), OptionalInt.of(1), true);
        session.setBreakpoint(1, true);
        boolean stopped = machine.beforeStep(1);
        session.setBreakpoint(1, false);
        machine.state(STATE_STOPPED_BREAK);
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> session.execute(() -> { throw failure; }, false));

        assertTrue(stopped);
        assertSame(failure, thrown);
        assertEquals(List.of(0), session.flow.instructionsBefore(1, 8));
        assertEquals(INSTRUCTION, machine.captureMode.get());
        assertEquals(0, machine.detached.get());
    }

    @Test
    public void manualAndTimedStepsKeepInstructionCaptureAndTraceEachStep() throws Exception {
        DebuggerTestMachine machine = machine(8);
        DebuggerSession session = machine.session(null);
        List<Debugging.Capture> capturesDuringSteps = new CopyOnWriteArrayList<>();
        AtomicInteger steps = new AtomicInteger();
        CountDownLatch finished = new CountDownLatch(1);
        machine.execution.addExecutionListener(state -> {
            if (state == STATE_STOPPED_NORMAL) finished.countDown();
        });
        when(machine.cpu.step()).thenAnswer(call -> {
            capturesDuringSteps.add(machine.captureMode.get());
            int at = steps.getAndIncrement();
            machine.observedStep(nop(at), OptionalInt.of(at + 1), true);
            return at >= 2 ? STATE_STOPPED_NORMAL : STATE_STOPPED_BREAK;
        });

        machine.execution.step().join();
        machine.execution.step(1, TimeUnit.MILLISECONDS).join();
        await(finished);
        machine.execution.runCompletion().join();

        assertEquals(List.of(INSTRUCTION, INSTRUCTION, INSTRUCTION), capturesDuringSteps);
        assertEquals(List.of(0, 1, 2), session.flow.instructionsBefore(3, 8));
        assertEquals(INSTRUCTION, machine.captureMode.get());
    }

    @Test
    public void recordingChangesWhileRunningApplyAtTheNextInstructionBoundary() throws Exception {
        DebuggerTestMachine machine = machine(8);
        DebuggerSession session = machine.session(null);
        StepView first = instruction(1);
        List<Debugging.Capture> captures = new ArrayList<>();
        machine.state(STATE_RUNNING);

        session.startRecording(options(FIRST, 1));
        captures.add(machine.captureMode.get());
        captures.add(captureAtNextInstruction(machine));
        session.setRecordingPaused(true);
        captures.add(captureAtNextInstruction(machine));
        machine.observedStep(nop(0), OptionalInt.of(1), true);
        session.setRecordingPaused(false);
        captures.add(captureAtNextInstruction(machine));
        capture(session, first);
        captures.add(machine.captureMode.get());
        List<StepView> firstRecording = views(session);
        machine.observedStep(nop(1), OptionalInt.of(2), true);
        session.startRecording(options(LAST, 2));
        captures.add(captureAtNextInstruction(machine));
        session.stopRecording();
        captures.add(captureAtNextInstruction(machine));

        assertEquals(List.of(
                INSTRUCTION, // recording requested during an instruction
                FULL,        // next instruction boundary
                INSTRUCTION, // paused
                FULL,        // resumed
                INSTRUCTION, // FIRST limit reached
                FULL,        // another recording
                INSTRUCTION  // stopped
        ), captures);
        assertEquals(List.of(first), firstRecording);
        assertEquals(List.of(0, 1), session.flow.instructionsBefore(2, 8));
    }

    @Test
    public void fileRecordingCapturesUntilStoppedAndIsCompleteAfterTheSessionCloses() throws Exception {
        DebuggerTestMachine machine = machine(8);
        DebuggerSession session = machine.session(null);
        Path file = file("run.emutrace");
        machine.state(STATE_RUNNING);

        startFileRecording(session, file);
        Debugging.Capture recordingCapture = captureAtNextInstruction(machine);
        capture(session, instruction(1));
        capture(session, instruction(2));
        session.stopRecording();
        Debugging.Capture stoppedCapture = captureAtNextInstruction(machine);
        capture(session, instruction(3));
        machine.execution.close();

        assertEquals(FULL, recordingCapture);
        assertEquals(INSTRUCTION, stoppedCapture);
        RecordingFile recorded = new RecordingFile(file);
        assertEquals(2, recorded.page(InstructionRecording.FIRST_PAGE).events.size());
        assertTrue(recorded.complete());
    }

    @Test
    public void debuggingSupportSwitchesCaptureOnlyBetweenInstructions() throws Exception {
        DebuggerTestMachine machine = machine(8);
        AtomicInteger fullCaptures = new AtomicInteger();
        DebuggingSupport support = new DebuggingSupport(() -> {}, () -> {},
                () -> { fullCaptures.incrementAndGet(); return addressInstruction(1, 1); }, active -> {});
        doAnswer(call -> support.observe(call.getArgument(0), call.getArgument(1)))
                .when(machine.debug).observe(any(), any(Debugging.Capture.class));
        DebuggerSession session = machine.session(null);
        machine.state(STATE_RUNNING);

        // Recording starts during an instruction, which stays traced but unrecorded.
        support.begin();
        session.startRecording(options(LAST, 2));
        support.end(true, Optional.of(nop(0)), OptionalInt.of(1));

        assertEquals(0, fullCaptures.get());
        assertTrue(recordedEvents(session).isEmpty());

        support.begin();
        support.end(true, Optional.of(nop(1)), OptionalInt.of(2));

        assertEquals(1, fullCaptures.get());
        assertEquals(1, recordedEvents(session).size());

        // Pausing during a fully captured instruction finishes its capture without recording it.
        support.begin();
        session.setRecordingPaused(true);
        support.end(true, Optional.of(nop(2)), OptionalInt.of(3));

        assertEquals(2, fullCaptures.get());
        assertEquals(1, recordedEvents(session).size());
        assertEquals(List.of(0, 1, 2), session.flow.instructionsBefore(3, 8));
    }

    @Test
    public void observedFlowSurvivesEditsMemoryWritesAndExecutionWithoutDecodingUntilCpuReset() throws Exception {
        DebuggerTestMachine machine = machine(256);
        Decoder decoder = mock(Decoder.class);
        when(machine.cpu.getDecoder()).thenReturn(decoder);
        DebuggerSession session = machine.session(null);
        UserAnnotations annotations = session.annotations();

        machine.observedStep(DecodedInstruction.of(100, 3, "BRANCH", "00 00 00"), OptionalInt.of(103), true);
        machine.observedStep(DecodedInstruction.of(100, 3, "BRANCH", "00 00 00"), OptionalInt.of(200), true);
        machine.observedStep(DecodedInstruction.of(200, 1, "FAILED", "00"), OptionalInt.of(201), false);
        machine.observedStep(null, OptionalInt.of(203), true);
        session.setBreakpoint(103, true);
        annotations.add(new UserAnnotations.Entry(100, "entry", "CODE"));
        machine.memoryChanged(100);
        machine.state(STATE_RUNNING);
        machine.state(STATE_STOPPED_BREAK);

        assertEquals(List.of(100), session.flow.instructionsBefore(256, 256));
        assertEquals(Set.of("100->103", "100->200"), edges(session, 100));
        assertEquals(Set.of("100->200"), edges(session, 200));
        assertSame(annotations, session.annotations());
        verifyNoInteractions(decoder);
        verify(machine.memory, never()).read(anyInt());

        machine.execution.reset().get(2, TimeUnit.SECONDS);

        assertTrue(session.flow.instructionsBefore(256, 256).isEmpty());
        assertTrue(edges(session, 100).isEmpty());
        assertTrue(edges(session, 200).isEmpty());
        assertEquals("entry", session.annotations().get(100).label);
    }

    @Test
    public void breakpointIsStoredOnceAndAddressesOutsideTheCpuAreRejected() throws Exception {
        DebuggerSession session = machine(2).session(null);

        session.setBreakpoint(1, true);
        session.setBreakpoint(1, true);

        assertEquals(List.of(1), session.config.getBreakpoints());
        assertTrue(session.isBreakpointSet(1));
        assertThrows(IllegalArgumentException.class, () -> session.setBreakpoint(-1, true));
        assertThrows(IllegalArgumentException.class, () -> session.setBreakpoint(2, true));

        session.setBreakpoint(1, false);

        assertTrue(session.config.getBreakpoints().isEmpty());
        assertFalse(session.isBreakpointSet(1));
    }

    @Test
    public void cpuWithoutDebuggingRejectsBreakpointsAndRecordingAfterValidatingTheLimit() throws Exception {
        DebuggerTestMachine machine = register(new DebuggerTestMachine(new byte[][] {new byte[2]}, 2, false));
        DebuggerSession session = machine.session(null);

        IllegalStateException breakpoint = assertThrows(IllegalStateException.class, () -> session.setBreakpoint(1, true));
        assertThrows(IllegalStateException.class, () -> session.startRecording(options(LAST, 1)));
        assertThrows(IllegalArgumentException.class, () -> session.startRecording(options(LAST, -1)));
        assertThrows(IllegalStateException.class, () -> session.recording.prepare(file("unsupported.emutrace"), null));

        assertEquals("Breakpoints unavailable for this CPU", breakpoint.getMessage());
        assertTrue(session.config.getBreakpoints().isEmpty());
        assertFalse(session.isBreakpointSet(1));
        assertFalse(session.recording.isRecording());
    }

    @Test
    public void memorylessCpuStopsAtABreakpointOnceAndRunsPastItOnResume() throws Exception {
        DebuggerTestMachine machine = machine(32);
        DebuggerSession session = machine.session(null, false);
        session.setBreakpoint(7, true);
        List<Boolean> stops = new ArrayList<>();

        machine.state(STATE_RUNNING);
        stops.add(machine.beforeStep(6));
        stops.add(machine.beforeStep(7));
        machine.state(STATE_STOPPED_BREAK);
        OptionalInt hit = session.takeBreakpointHit();
        machine.state(STATE_RUNNING);
        stops.add(machine.beforeStep(7));
        stops.add(machine.beforeStep(7));
        machine.state(STATE_STOPPED_BREAK);
        machine.state(STATE_RUNNING);
        machine.state(STATE_STOPPED_BREAK);
        OptionalInt hitAfterRestart = session.takeBreakpointHit();

        assertEquals(List.of(false, true, false, true), stops);
        assertEquals(OptionalInt.of(7), hit);
        // Starting again discards the untaken hit, and pausing at the breakpoint creates none.
        assertTrue(hitAfterRestart.isEmpty());
        assertEquals(32, session.addressSpaceSize());
        verifyNoInteractions(machine.memory);
    }

    @Test(timeout = 5000)
    public void manualStepSkipsOnlyItsOwnBreakpointCheck() throws Exception {
        DebuggerTestMachine machine = machine(1);
        DebuggerSession session = machine.session(null);
        session.setBreakpoint(0, true);
        IllegalStateException failure = new IllegalStateException("Step failed before the instruction hook");
        List<Boolean> stopsDuringStep = new CopyOnWriteArrayList<>();
        doAnswer(call -> {
            session.editMachine(() -> machine.values.put("A", 9L));
            stopsDuringStep.add(machine.beforeStep(0));
            return STATE_STOPPED_BREAK;
        }).doThrow(failure).when(machine.cpu).step();

        machine.execution.step().join();
        CompletionException failedStep = assertThrows(CompletionException.class, () -> machine.execution.step().join());
        boolean stopsAfterFailedStep = machine.beforeStep(0);

        assertEquals(List.of(false), stopsDuringStep);
        assertEquals(9L, machine.values.get("A"));
        assertSame(failure, failedStep.getCause());
        assertTrue(stopsAfterFailedStep);
        assertEquals(OptionalInt.of(0), session.takeBreakpointHit());
    }

    @Test
    public void failedProgramLoadLeavesTheCpuUnresetAndRetryResetsToZero() throws Exception {
        DebuggerTestMachine machine = machine(32);
        DebuggerSession session = machine.session(null, true, mock(Compiler.class));
        CompiledProgram<?> program = new CompiledProgram<>(new ByteCode(1, new byte[] {0x07}), OptionalInt.empty(),
                List.of(), Map.of(), List.of());
        MemoryAnnotations.Entry userNote = new MemoryAnnotations.Entry(5, 0, 1, 2, "note", "user note", null);
        session.annotationEngine.put(userNote);
        IllegalStateException failure = new IllegalStateException("load failed");
        AtomicInteger loads = new AtomicInteger();
        Runnable load = () -> {
            if (loads.getAndIncrement() == 0) throw failure;
            machine.memoryChanged(1);
        };

        CompletionException failed = assertThrows(CompletionException.class,
                () -> machine.execution.loadProgram(program, load, null).join());

        assertSame(failure, failed.getCause());
        verify(machine.cpu, never()).reset(anyInt());

        long revision = session.memoryRevision();
        machine.execution.loadProgram(program, load, null).join();

        verify(machine.cpu).reset(0);
        assertTrue(session.memoryRevision() > revision);
        assertFalse(session.isSourceSteppingUnavailable());
        assertSame(userNote, session.annotationEngine.get(5, 0));
    }

    @Test
    public void pluginSourceAnnotationsBecomeStaleAfterAMemoryWriteOrExecution() throws Exception {
        SourceCodePosition position = SourceCodePosition.of(1, 0, "program.asm");
        MemoryAnnotations.Entry source = new MemoryAnnotations.Entry(7, 0, 1, 2, "source", "", position);
        DebuggerTestMachine written = machine(32);
        DebuggerSession writtenSession = written.session(null);
        writtenSession.annotationEngine.put(source);
        DebuggerTestMachine executed = machine(32);
        DebuggerSession executedSession = executed.session(null);
        executedSession.annotationEngine.put(source);
        Optional<SourceCodePosition> beforeWrite = writtenSession.sourceAt(1);
        Optional<SourceCodePosition> beforeExecution = executedSession.sourceAt(1);

        written.memoryChanged(1);
        executed.state(STATE_RUNNING);
        executed.state(STATE_STOPPED_BREAK);

        assertEquals(Optional.of(position), beforeWrite);
        assertEquals(Optional.of(position), beforeExecution);
        assertTrue(writtenSession.sourceAt(1).isEmpty());
        assertTrue(executedSession.sourceAt(1).isEmpty());
        assertSame(source, writtenSession.annotationEngine.get(7, 0));
        assertSame(source, executedSession.annotationEngine.get(7, 0));
    }

    @Test
    public void firstModeKeepsTheOldestStepsOfAnySizeAndCompletesAtTheLimit() throws Exception {
        DebuggerSession session = machine(1).session(null);
        String wide = "x".repeat(65537);
        StepView view = new StepView(wide, "wide", OptionalInt.of(0),
                List.of(new ViewRow("State", "Value", wide, wide, false, List.of(), List.of())));
        session.startRecording(options(FIRST, 1000));

        for (int i = 0; i < 1001; i++) capture(session, view);

        List<InstructionRecording.Event> retained = recordedEvents(session);
        assertEquals(1000, retained.size());
        assertEquals(1L, retained.get(0).sequence);
        assertEquals(1000L, retained.get(999).sequence);
        assertFalse(session.recording.isRecording());
        assertTrue(activeRecording(session).isComplete());
    }

    @Test
    public void invalidOptionsKeepThePreviousRecordingAndAValidOneReplacesIt() throws Exception {
        DebuggerSession session = machine(8).session(null);
        StepView first = instruction(1);
        session.startRecording(options(LAST, 2));
        capture(session, first);

        for (InstructionRecording.Options invalid : List.of(options(LAST, 0), options(LAST, 1_000_001),
                options(LAST, 2, 5, 3), options(LAST, 2, -1, 3), options(LAST, 2, 0, 8))) {
            assertThrows(IllegalArgumentException.class, () -> session.startRecording(invalid));
        }

        assertTrue(session.recording.isRecording());
        assertEquals(List.of(first), views(session));

        session.startRecording(options(LAST, 1));
        capture(session, instruction(2));
        capture(session, instruction(3));

        List<InstructionRecording.Event> events = recordedEvents(session);
        assertEquals(1, events.size());
        assertEquals(3, events.get(0).sequence);
    }

    @Test
    public void pausedOrStoppedRecordingSkipsStepsInBothModesAndCannotBePausedAfterStop() throws Exception {
        for (InstructionRecording.Mode mode : InstructionRecording.Mode.values()) {
            DebuggerTestMachine machine = machine(8);
            DebuggerSession session = machine.session(null);
            StepView first = addressInstruction(1, 3);
            StepView second = addressInstruction(2, 5);
            session.startRecording(options(mode, 2, 3, 5));
            capture(session, first);

            session.setRecordingPaused(true);
            capture(session, addressInstruction(3, 4));

            assertTrue(session.recording.isPaused());
            assertTrue(session.recording.isRecording());
            assertEquals(INSTRUCTION, machine.captureMode.get());

            session.setRecordingPaused(false);

            assertFalse(session.recording.isPaused());
            assertEquals(FULL, machine.captureMode.get());

            capture(session, second);
            session.stopRecording();
            capture(session, addressInstruction(4, 4));

            assertEquals(mode.toString(), List.of(first, second), views(session));
            assertEquals(INSTRUCTION, machine.captureMode.get());
            assertEquals(mode, activeRecording(session).options().mode);
            assertThrows(IllegalStateException.class, () -> session.setRecordingPaused(true));
        }
    }

    @Test
    public void addressRangeRecordsStepsAtBothBoundsAndSkipsStepsOutsideIt() throws Exception {
        DebuggerSession session = machine(8).session(null);
        StepView from = addressInstruction(2, 3);
        StepView through = addressInstruction(3, 5);
        StepView inside = addressInstruction(4, 4);
        session.startRecording(options(LAST, 3, 3, 5));

        capture(session, addressInstruction(1, 2));
        capture(session, from);
        capture(session, through);
        capture(session, inside);
        capture(session, addressInstruction(5, 6));

        assertEquals(List.of(from, through, inside), views(session));
    }

    @Test
    public void sessionWithoutAControllerFollowsRunNotificationsAndStartsNoCpuThread() {
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(1);
        Set<Thread> before = cpuThreads();

        try (DebuggerSession session = new DebuggerSession(cpu, "Test CPU", context(cpu), null, null, new MemoryAnnotations())) {
            session.executionChanged(STATE_STOPPED_BREAK, STATE_RUNNING);

            assertEquals(STATE_STOPPED_BREAK, session.cpuContext.getRunState());
            assertThrows(IllegalStateException.class, session::requirePaused);

            session.executionChanged(STATE_RUNNING, STATE_STOPPED_BREAK);

            session.requirePaused();
        }
        Set<Thread> created = cpuThreads();
        created.removeAll(before);
        assertTrue(created.isEmpty());
    }

    @Test(timeout = 5000)
    public void closeIsRejectedDuringAMachineEditAndReleasesTheSessionOnceAfterAFailedEdit() throws Exception {
        DebuggerTestMachine machine = machine(1);
        DebuggerSession session = machine.session(null);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> edit = machine.execution.runWhilePaused(() -> {
            entered.countDown();
            await(release);
        });

        try {
            await(entered);
            assertThrows(IllegalStateException.class, session::close);
            session.requirePaused();
        } finally {
            release.countDown();
        }
        edit.join();

        assertThrows(IllegalArgumentException.class, () -> session.editMachine(() -> {
            throw new IllegalArgumentException("edit failed");
        }));
        session.close();
        session.close();

        assertFalse(machine.execution.isBusy());
        verify(machine.memory, times(1)).removeMemoryListener(any());
        assertThrows(IllegalStateException.class, session::requirePaused);
    }

    @Test
    public void runningSessionClosesOnlyAfterItsOwnerStopsExecution() throws Exception {
        DebuggerTestMachine machine = machine(1);
        DebuggerSession session = machine.session(null);
        session.startRecording(options(LAST, 2));
        machine.state(STATE_RUNNING);

        assertThrows(IllegalStateException.class, session::close);
        assertEquals(STATE_RUNNING, machine.execution.getRunState());

        machine.execution.close();

        assertNull(machine.captureMode.get());
        assertTrue(machine.memoryListeners.isEmpty());
        assertThrows(IllegalStateException.class, session::requirePaused);
    }

    @Test
    public void failedMemoryListenerRegistrationStartsNoCpuThread() {
        CPU cpu = mockCpu();
        MemoryContext<?> memory = mock(MemoryContext.class);
        when(cpu.getAddressSpaceSize()).thenReturn(1);
        IllegalStateException failure = new IllegalStateException("Memory listener rejected");
        doThrow(failure).when(memory).addMemoryListener(any());
        Set<Thread> before = cpuThreads();

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> new DebuggerSession(cpu, "Test CPU", context(cpu), memory, null, new MemoryAnnotations()));

        assertSame(failure, thrown);
        Set<Thread> created = cpuThreads();
        created.removeAll(before);
        assertTrue(created.isEmpty());
        verify(context(cpu), never()).getCpuFrequencyKhz();
    }

    @Test
    public void sparseAddressSpaceKeepsBreakpointsAndAnnotationsWhileMemorySizeChanges() throws Exception {
        DebuggerTestMachine machine = machine(1);
        AtomicInteger occupied = new AtomicInteger();
        when(machine.cpu.getAddressSpaceSize()).thenReturn(Integer.MAX_VALUE);
        when(machine.memory.getSize()).thenAnswer(call -> occupied.get());
        DebuggerSession session = machine.session(null);
        int last = Integer.MAX_VALUE - 1;
        session.annotationEngine.put(new MemoryAnnotations.Entry(99, 1, last, Integer.MAX_VALUE, "label", "last cell", null));
        session.setBreakpoint(last, true);
        session.annotations().add(new UserAnnotations.Entry(last, "metadata", "CODE"));

        occupied.set(1);
        machine.memoryListeners.forEach(MemoryContext.MemoryListener::memorySizeChanged);
        occupied.set(0);
        machine.memoryListeners.forEach(MemoryContext.MemoryListener::memorySizeChanged);

        assertEquals(Integer.MAX_VALUE, session.addressSpaceSize());
        assertTrue(session.isBreakpointSet(last));
        assertEquals("metadata", session.annotations().get(last).label);
        assertEquals("last cell", session.annotationEngine.get(99, 1).text);
        verify(machine.memory, never()).read(anyInt());
    }

    @Test
    public void debuggerSettingsAreSavedInTheComputerConfigFileAndRestoredAfterMovingIt() throws Exception {
        Path file = file("computer.toml");
        Path moved = temporary.newFolder("relocated").toPath().resolve("renamed.toml");
        try (ComputerConfig config = ComputerConfig.create("Test computer", file)) {
            DebuggerSession session = machine(3).session(config.getConfig());
            session.editAnnotations(annotations -> annotations.add(new UserAnnotations.Entry(1, "Entrée\nsecond line", "DATA")));
            session.update(() -> session.config.setWatches(List.of("A + 1", "unknown + 1")));
            session.setBreakpoint(1, true);
            session.setBreakpoint(2, true);
            session.setBreakpoint(1, false);
        }
        Files.move(file, moved);

        // A different memory layout restores the same debugger settings without reading memory.
        try (ComputerConfig config = ComputerConfig.load(moved)) {
            DebuggerTestMachine reopened = machine(4);
            DebuggerSession session = reopened.session(config.getConfig());

            assertEquals("Test computer", config.getName());
            assertEquals(List.of("A + 1", "unknown + 1"), config.getConfig().get("debugger.watches"));
            assertEquals(List.of(2), config.getConfig().get("debugger.breakpoints"));
            assertEquals("Entrée\nsecond line", firstAnnotation(config.getConfig()).get("label"));
            assertEquals("1", session.watchValues().get("A + 1").text);
            assertTrue(session.watchErrors().containsKey("unknown + 1"));
            assertEquals(Set.of(2), Set.copyOf(session.config.getBreakpoints()));
            assertTrue(session.isBreakpointSet(2));
            assertEquals("Entrée\nsecond line", session.annotations().get(1).label);
            verify(reopened.memory, never()).read(anyInt());
        }
    }

    @Test
    public void editsWhileRunningAndClearedAnnotationsAreWrittenImmediately() throws Exception {
        Path file = file("computer.toml");
        MemoryAnnotations.Entry compiler = new MemoryAnnotations.Entry(17, 1, 0, 1, "source", "compiler", null);
        try (ComputerConfig config = ComputerConfig.create("Test computer", file)) {
            DebuggerTestMachine machine = machine(3);
            DebuggerSession session = machine.session(config.getConfig());
            session.annotationEngine.put(compiler);
            session.editAnnotations(annotations -> annotations.add(new UserAnnotations.Entry(1, "buffer", "DATA")));
            UserAnnotations.Entry buffer = session.annotations().get(1);
            machine.state(STATE_RUNNING);

            session.editAnnotations(annotations ->
                    annotations.update(new UserAnnotations.Entry(buffer.id, 1, 3, "edited buffer", "DATA")));
            session.update(() -> session.editWatches(watches -> watches.add("A * 2")));

            assertEquals(STATE_RUNNING, machine.execution.getRunState());
            verify(machine.cpu, never()).step();
            assertEquals("edited buffer", firstAnnotation(saved(file)).get("label"));
            assertEquals(List.of("A * 2"), saved(file).get("debugger.watches"));

            machine.state(STATE_STOPPED_BREAK);
            session.editAnnotations(annotations -> annotations.entries().forEach(annotations::remove));

            assertSame(compiler, session.annotationEngine.get(17, 1));
            assertEquals(List.of(), saved(file).get("debugger.annotations"));
        }
        try (var files = Files.list(temporary.getRoot().toPath())) {
            assertEquals(List.of(file), files.collect(Collectors.toList()));
        }
    }

    @Test
    public void malformedSavedAnnotationIsSkippedWithoutDroppingOthers() throws Exception {
        Path file = temporary.newFile("computer.toml").toPath();
        Files.writeString(file, "name = 'Test computer'\n"
                + "[[debugger.annotations]]\naddress = 0\nend = 1\nlabel = 'valid first'\nkind = 'CODE'\n"
                + "[[debugger.annotations]]\naddress = 1\nend = 99\nlabel = 'invalid later'\nkind = 'DATA'\n");
        MemoryAnnotations engine = new MemoryAnnotations();
        MemoryAnnotations.Entry compiler = new MemoryAnnotations.Entry(17, 1, 0, 1, "source", "compiler", null);
        engine.put(compiler);

        try (ComputerConfig config = ComputerConfig.load(file)) {
            DebuggerSession session = open(machine(2), config.getConfig(), engine);

            assertEquals(Set.of("valid first"), labels(session));
            assertSame(compiler, engine.get(17, 1));
        }
    }

    @Test
    public void failedAtomicWriteKeepsThePreviousComputerConfigFileAndCanBeRetried() throws Exception {
        Path file = file("computer.toml");
        try (ComputerConfig config = ComputerConfig.create("Test computer", file)) {
            DebuggerSession session = machine(2).session(config.getConfig());
            session.config.setWatches(List.of("A", "A + 1"));
            session.editAnnotations(annotations -> annotations.add(new UserAnnotations.Entry(1, "before", "DATA")));
            UserAnnotations.Entry updated = new UserAnnotations.Entry(session.annotations().get(1).id, 1, 2, "after", "CODE");
            byte[] previous = Files.readAllBytes(file);
            Path blockedWrite = Files.createDirectory(file.resolveSibling(IoUtils.tempConfigFileName(file)));

            assertThrows(WritingException.class, () -> session.editAnnotations(annotations -> annotations.update(updated)));
            assertArrayEquals(previous, Files.readAllBytes(file));

            Files.delete(blockedWrite);
            session.editAnnotations(annotations -> annotations.update(updated));

            Config saved = saved(file);
            assertEquals(List.of("A", "A + 1"), saved.get("debugger.watches"));
            assertEquals("after", firstAnnotation(saved).get("label"));
            assertEquals("CODE", firstAnnotation(saved).get("kind"));
        }
    }

    @Test
    public void sessionWithoutComputerConfigurationKeepsDebuggerSettingsInMemory() throws Exception {
        DebuggerSession session = machine(1).session(null);

        session.update(() -> session.editWatches(watches -> watches.add("unknown + 1")));
        session.annotations().add(new UserAnnotations.Entry(0, "temporary", "DATA"));

        assertEquals(List.of("unknown + 1"), session.config.getWatches());
        assertTrue(session.watchErrors().containsKey("unknown + 1"));
        assertEquals("temporary", session.annotations().get(0).label);
    }

    @Test
    public void savedAnnotationsMergeWithUserEditsMadeWhileTheyLoad() throws Exception {
        Config settings = Config.inMemory();
        DebuggerSession original = machine(3).session(settings);
        original.editAnnotations(annotations -> {
            annotations.add(new UserAnnotations.Entry(0, "disk old", "CODE"));
            annotations.add(new UserAnnotations.Entry(1, "disk retained", "DATA"));
        });
        MemoryAnnotations engine = spy(new MemoryAnnotations());
        AtomicBoolean firstRevision = new AtomicBoolean(true);
        doAnswer(call -> {
            long revision = (long) call.callRealMethod();
            if (firstRevision.getAndSet(false)) {
                engine.put(new MemoryAnnotations.Entry(UserAnnotations.OWNER, 1L << 40, 0, 1, "CODE", "live edit", null));
                engine.put(new MemoryAnnotations.Entry(17, 1, 2, 3, "source", "", null));
            }
            return revision;
        }).when(engine).revision();

        DebuggerSession reopened = open(machine(3), settings, engine);

        assertEquals(Set.of("live edit", "disk old", "disk retained"), labels(reopened));
        assertNotNull(engine.get(17, 1));
    }

    private DebuggerTestMachine machine(int size) throws Exception {
        return register(new DebuggerTestMachine(new byte[][] {new byte[size]}, size));
    }

    private DebuggerTestMachine register(DebuggerTestMachine machine) {
        machines.add(machine);
        return machine;
    }

    private static DebuggerSession open(DebuggerTestMachine machine, Config settings, MemoryAnnotations engine) {
        DebuggerSession session = new DebuggerSession(machine.cpu, "Test CPU", context(machine.cpu), machine.memory, settings, engine);
        machine.execution = TestCpu.execution(session);
        return session;
    }

    private Path file(String name) {
        return temporary.getRoot().toPath().resolve(name);
    }

    private static InstructionRecording.Options options(InstructionRecording.Mode mode, int limit) {
        return new InstructionRecording.Options(mode, limit, null);
    }

    private static InstructionRecording.Options options(InstructionRecording.Mode mode, int limit, int from, int to) {
        return new InstructionRecording.Options(mode, limit, new InstructionRecording.AddressRange(from, to));
    }

    private static void startFileRecording(DebuggerSession session, Path file) throws IOException {
        session.recording.prepare(file, null);
        List<InstructionRecording.Recording> recordings = session.recording.recordings();
        session.startPreparedRecording(recordings.get(recordings.size() - 1));
    }

    private static String observation(DebuggerTestMachine machine, DebuggerSession session) {
        return machine.captureMode.get() + (session.canBatchInstructions() ? " batched" : " unbatched");
    }

    /** Reaches an instruction boundary, where observation changes requested while running apply. */
    private static Debugging.Capture captureAtNextInstruction(DebuggerTestMachine machine) {
        machine.beforeStep(0);
        return machine.captureMode.get();
    }

    private static DecodedInstruction nop(int address) {
        return DecodedInstruction.of(address, 1, "NOP", "00");
    }

    private static ExecutedBlock block(int address) {
        return new ExecutedBlock(List.of(nop(address)), List.of(new ExecutedBlock.Transition(address, address + 1)),
                address, address + 1);
    }

    private static StepView instruction(long sequence) {
        return addressInstruction(sequence, 0);
    }

    private static StepView addressInstruction(long sequence, int address) {
        return new StepView("Step " + sequence, "nop", OptionalInt.of(address), List.of());
    }

    private static void capture(DebuggerSession session, StepView view) {
        session.afterStep(true, Optional.empty(), OptionalInt.empty(), Optional.of(view));
    }

    private static List<StepView> views(DebuggerSession session) {
        return recordedEvents(session).stream().map(event -> event.view).collect(Collectors.toList());
    }

    private static Set<String> edges(DebuggerSession session, int address) {
        return session.flow.edgesAt(address).stream().map(edge -> edge.from + "->" + edge.to).collect(Collectors.toSet());
    }

    private static Set<String> labels(DebuggerSession session) {
        return session.annotations().entries().stream().map(entry -> entry.label).collect(Collectors.toSet());
    }

    /** Reads the computer config file as it is on disk. */
    private static Config saved(Path file) {
        try (ComputerConfig saved = ComputerConfig.load(file)) {
            return Config.copy(saved.getConfig());
        }
    }

    private static Config firstAnnotation(Config config) {
        return config.<List<Config>>get("debugger.annotations").get(0);
    }

    private static Set<Thread> cpuThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.isAlive() && thread.getName().equals("machine-cpu"))
                .collect(Collectors.toSet());
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue("Barrier timed out", latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }
}
