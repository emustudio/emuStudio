/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.UserAnnotations;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.TestComputer;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.InOrder;

import javax.swing.JPanel;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.execution;
import static net.emustudio.application.TestCpu.mockCpu;
import static net.emustudio.application.virtualcomputer.TestComputer.plugin;
import static net.emustudio.emulib.plugin.cpu.CPU.RunState.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/**
 * The machine runs all CPU work on one machine-cpu thread. A command that needs a paused CPU interrupts it and
 * completes only after the CPU actually exits; {@link CpuGate} plays a CPU that notices the interrupt late.
 */
public class EmulationControllerTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test(timeout = 5000)
    public void executionListenersSeeEachPublishedStateUntilRemoved() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.step()).thenReturn(STATE_STOPPED_BREAK);
        try (EmulationController controller = execution(cpu)) {
            List<String> published = new CopyOnWriteArrayList<>();
            Consumer<CPU.RunState> listener = state -> published.add(
                    state.name() + " current=" + controller.getRunState().name() + " busy=" + controller.isBusy());
            controller.addExecutionListener(listener);

            await(controller.step());
            controller.removeExecutionListener(listener);
            await(controller.step());

            assertEquals(List.of(
                    "STATE_RUNNING current=STATE_RUNNING busy=true",
                    "STATE_STOPPED_BREAK current=STATE_STOPPED_BREAK busy=false"), published);
        }
    }

    @Test(timeout = 5000)
    public void startRunsUntilPauseWhichWaitsForTheCpuToExitAndRejectsCommandsMeanwhile() throws Exception {
        CpuGate gate = new CpuGate(STATE_RUNNING);
        CPU cpu = cpuHeldBy(gate);
        Runnable edit = mock(Runnable.class);
        EmulationController controller = execution(cpu);
        List<String> published = new CopyOnWriteArrayList<>();
        controller.addExecutionListener(state ->
                published.add(state.name() + (gate.hasExited() ? " after exit" : " before exit")));
        try (controller; gate) {
            assertEquals(STATE_RUNNING, await(controller.start()));
            gate.awaitEntered();

            assertEquals(STATE_RUNNING, controller.getRunState());
            assertFalse(controller.isBusy());
            assertFalse(controller.runCompletion().isDone());

            CompletableFuture<CPU.RunState> paused = controller.pause();
            gate.awaitInterrupted();

            assertPending(paused);
            assertTrue(controller.isBusy());
            assertRejected(controller.start());
            assertRejected(controller.step());
            assertRejected(controller.reset());
            assertRejected(controller.runWhilePaused(edit));
            gate.release();

            assertEquals(STATE_STOPPED_BREAK, await(paused));
            assertFalse(controller.isBusy());
            assertEquals(List.of("STATE_RUNNING before exit", "STATE_STOPPED_BREAK after exit"), published);
            verifyNoInteractions(edit);
            verify(cpu, never()).step();
            verify(cpu, never()).reset();
        }
    }

    @Test(timeout = 5000)
    public void resetWaitsForTheCpuToExitThenResetsCompilerMemoryDevicesAndCpu() throws Exception {
        CpuGate gate = new CpuGate(STATE_RUNNING);
        CPU cpu = cpuHeldBy(gate);
        Compiler compiler = mock(Compiler.class);
        Memory memory = mock(Memory.class);
        Device device = mock(Device.class);
        EmulationController controller = new EmulationController(cpu, context(cpu), memory, List.of(device), compiler);
        try (controller; gate) {
            startHeld(controller, gate);
            CompletableFuture<CPU.RunState> reset = controller.reset(0x100);
            gate.awaitInterrupted();

            assertPending(reset);
            verifyNoInteractions(compiler, memory, device);
            gate.release();

            assertEquals(STATE_STOPPED_BREAK, await(reset));
            InOrder order = inOrder(compiler, memory, device, cpu);
            order.verify(compiler).reset();
            order.verify(memory).reset();
            order.verify(device).reset();
            order.verify(cpu).reset(0x100);
        }
    }

    @Test(timeout = 5000)
    public void cpuResetAndDeviceResetLeaveTheOtherPluginsAlone() throws Exception {
        CPU cpu = mockCpu();
        Memory memory = mock(Memory.class);
        Device device = mock(Device.class);
        try (EmulationController controller = new EmulationController(cpu, context(cpu), memory, List.of(device))) {
            assertEquals(STATE_STOPPED_BREAK, await(controller.resetCpu(0x1234)));
            verify(cpu).reset(0x1234);
            verifyNoInteractions(memory, device);

            await(controller.resetDevices());
            verify(device).reset();
            verifyNoInteractions(memory);
        }
    }

    @Test(timeout = 5000)
    public void cpuHaltWinsTheRaceWithPause() throws Exception {
        assertCpuStopStateWins(STATE_STOPPED_NORMAL, EmulationController::pause);
    }

    @Test(timeout = 5000)
    public void cpuBreakpointWinsTheRaceWithStop() throws Exception {
        assertCpuStopStateWins(STATE_STOPPED_BREAK, EmulationController::stop);
    }

    @Test(timeout = 5000)
    public void closeWaitsForTheCpuAndAQueuedResetEvenWhenTheResetViewIsCancelled() throws Exception {
        CpuGate gate = new CpuGate(STATE_RUNNING);
        CPU cpu = cpuHeldBy(gate);
        Memory memory = mock(Memory.class);
        EmulationController controller = new EmulationController(cpu, context(cpu), memory, List.of());
        try (controller; gate) {
            startHeld(controller, gate);
            controller.reset().cancel(true);
            gate.awaitInterrupted();
            CompletableFuture<Void> closed = controller.closeAsync();

            assertPending(closed);
            assertRejected(controller.step());
            verifyNoInteractions(memory);
            gate.release();

            await(closed);
            verify(memory).reset();
            verify(cpu).reset();
            verify(cpu, never()).destroy();
        }
    }

    @Test(timeout = 5000)
    public void cancelledRunAndCloseViewsDoNotPretendTheCpuExited() throws Exception {
        CpuGate gate = new CpuGate(STATE_RUNNING);
        EmulationController controller = execution(cpuHeldBy(gate));
        try (controller; gate) {
            startHeld(controller, gate);
            assertTrue(controller.runCompletion().cancel(true));
            controller.closeAsync().cancel(true);
            gate.awaitInterrupted();
            CompletableFuture<Void> closed = controller.closeAsync();
            CompletableFuture<CPU.RunState> run = controller.runCompletion();

            assertPending(closed);
            assertFalse(gate.hasExited());
            gate.release();

            await(closed);
            assertEquals(STATE_STOPPED_NORMAL, await(run));
        }
    }

    @Test(timeout = 5000)
    public void thrownCpuFailureCompletesTheRunExceptionallyAndStillAllowsReset() throws Exception {
        CPU cpu = mockCpu();
        IllegalStateException failure = new IllegalStateException("broken instruction");
        when(cpu.execute()).thenThrow(failure);
        try (EmulationController controller = execution(cpu)) {
            await(controller.start());

            assertSame(failure, assertThrows(ExecutionException.class,
                    () -> await(controller.runCompletion())).getCause());
            assertEquals(STATE_STOPPED_BAD_INSTR, controller.getRunState());
            assertEquals(STATE_STOPPED_BREAK, await(controller.reset()));
            verify(cpu).reset();
        }
    }

    @Test(timeout = 5000)
    public void cpuAndHostListenersSeeTheSameStepFailure() throws Exception {
        assertStepFailure(new IndexOutOfBoundsException("instruction fetch outside memory"), STATE_STOPPED_ADDR_FALLOUT);
        assertStepFailure(new Exception(new IndexOutOfBoundsException()), STATE_STOPPED_ADDR_FALLOUT);
        assertStepFailure(new InvalidInstructionException("unknown opcode"), STATE_STOPPED_BAD_INSTR);
    }

    @Test(timeout = 5000)
    public void pauseRightAfterStartIsNotLost() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.execute()).thenAnswer(call -> {
            while (!Thread.currentThread().isInterrupted()) Thread.yield();
            return STATE_RUNNING;
        });
        try (EmulationController controller = execution(cpu)) {
            await(controller.start());

            assertEquals(STATE_STOPPED_BREAK, await(controller.pause()));
            assertEquals(STATE_STOPPED_BREAK, await(controller.runCompletion()));
        }
    }

    @Test(timeout = 5000)
    public void stepEditAndRunShareOneMachineThreadThatEndsOnClose() throws Exception {
        CPU cpu = mockCpu();
        Set<Thread> threads = ConcurrentHashMap.newKeySet();
        AtomicBoolean busyDuringEdit = new AtomicBoolean();
        when(cpu.step()).thenAnswer(call -> {
            threads.add(Thread.currentThread());
            return STATE_RUNNING;
        });
        when(cpu.execute()).thenAnswer(call -> {
            threads.add(Thread.currentThread());
            return STATE_STOPPED_BREAK;
        });
        try (EmulationController controller = execution(cpu)) {
            assertEquals("A step the CPU did not stop ends at a break", STATE_STOPPED_BREAK, await(controller.step()));
            await(controller.runWhilePaused(() -> {
                threads.add(Thread.currentThread());
                busyDuringEdit.set(controller.isBusy());
            }));
            await(controller.start());
            await(controller.runCompletion());

            assertTrue(busyDuringEdit.get());
        }

        assertEquals(1, threads.size());
        Thread machine = threads.iterator().next();
        assertEquals("machine-cpu", machine.getName());
        machine.join(1000);
        assertFalse("A closed machine must not keep its thread", machine.isAlive());
        verify(context(cpu), never()).getCpuFrequencyKhz();
    }

    @Test(timeout = 5000)
    public void failedPausedEditKeepsTheRunStateAndAllowsAnotherEdit() throws Exception {
        IllegalArgumentException failure = new IllegalArgumentException("register value outside range");
        Runnable edit = mock(Runnable.class);
        try (EmulationController controller = execution(mockCpu())) {
            CompletableFuture<Void> rejected = controller.runWhilePaused(() -> { throw failure; });

            assertSame(failure, assertThrows(ExecutionException.class, () -> await(rejected)).getCause());
            assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
            assertFalse(controller.isBusy());
            await(controller.runWhilePaused(edit));
            verify(edit).run();
        }
    }

    @Test(timeout = 5000)
    public void loadWaitsForTheCpuToExitThenWritesMemoryAndResetsCpuToTheEntryPoint() throws Exception {
        CpuGate gate = new CpuGate(STATE_RUNNING);
        CPU cpu = cpuHeldBy(gate);
        Runnable writeMemory = mock(Runnable.class);
        EmulationController controller = execution(cpu);
        try (controller; gate) {
            startHeld(controller, gate);
            CompletableFuture<Void> load = controller.loadProgram(programAt(0xC000), writeMemory, null);
            gate.awaitInterrupted();

            assertPending(load);
            verifyNoInteractions(writeMemory);
            gate.release();

            await(load);
            InOrder order = inOrder(writeMemory, cpu);
            order.verify(writeMemory).run();
            order.verify(cpu).reset(0xC000);
        }
    }

    @Test(timeout = 5000)
    public void failedQueuedLoadCanBeRetried() throws Exception {
        CPU cpu = mockCpu();
        CpuGate firstReset = new CpuGate(STATE_STOPPED_BREAK);
        doAnswer(call -> firstReset.hold()).when(cpu).reset(0x10);
        LinkageError failure = new LinkageError("Memory plugin load failed");
        Runnable writeMemory = mock(Runnable.class);
        doThrow(failure).doNothing().when(writeMemory).run();
        CompiledProgram<?> retried = programAt(0x20);
        EmulationController controller = execution(cpu);
        try (controller; firstReset) {
            CompletableFuture<Void> firstLoad = controller.loadProgram(programAt(0x10), () -> {}, null);
            firstReset.awaitEntered();
            CompletableFuture<Void> queuedLoad = controller.loadProgram(retried, writeMemory, null);
            assertRejected(controller.start());
            firstReset.release();

            await(firstLoad);
            assertSame(failure, assertThrows(ExecutionException.class, () -> await(queuedLoad)).getCause());
            verify(cpu, never()).reset(0x20);

            await(controller.loadProgram(retried, writeMemory, null));
            verify(cpu).reset(0x20);
        }
    }

    @Test(timeout = 5000)
    public void pauseStopResetAndCloseEachCancelTimedStepping() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.step()).thenReturn(STATE_STOPPED_BREAK);
        EmulationController controller = execution(cpu);
        try (controller) {
            startDayLongTimedRun(controller);
            await(controller.pause());
            assertFalse("pause", controller.isTimedRunning());

            startDayLongTimedRun(controller);
            assertEquals(STATE_STOPPED_NORMAL, await(controller.stop()));
            assertFalse("stop", controller.isTimedRunning());
            await(controller.reset());

            startDayLongTimedRun(controller);
            await(controller.reset());
            assertFalse("reset", controller.isTimedRunning());

            startDayLongTimedRun(controller);
            await(controller.closeAsync());
            assertFalse("close", controller.isTimedRunning());
            assertRejected(controller.step());
        }
        verify(cpu, times(4)).step();
    }

    @Test(timeout = 5000)
    public void timedSteppingRepeatsUntilTheCpuStopsOnItsOwn() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.step()).thenReturn(STATE_STOPPED_BREAK, STATE_STOPPED_BREAK, STATE_STOPPED_NORMAL);
        CountDownLatch halted = new CountDownLatch(1);
        try (EmulationController controller = execution(cpu)) {
            controller.addExecutionListener(state -> { if (state == STATE_STOPPED_NORMAL) halted.countDown(); });

            await(controller.step(1, TimeUnit.MILLISECONDS));

            assertTrue(halted.await(2, TimeUnit.SECONDS));
            assertFalse(controller.isTimedRunning());
            verify(cpu, after(100).times(3)).step();
        }
    }

    @Test(timeout = 5000)
    public void intervalSetDuringAnInstructionReplacesTheOldOne() throws Exception {
        CPU cpu = mockCpu();
        CpuGate firstStep = new CpuGate(STATE_STOPPED_BREAK);
        when(cpu.step()).thenAnswer(call -> firstStep.hold()).thenReturn(STATE_STOPPED_BREAK);
        EmulationController controller = execution(cpu);
        try (controller; firstStep) {
            await(controller.step(1, TimeUnit.MILLISECONDS));
            firstStep.awaitEntered();
            await(controller.step(1, TimeUnit.DAYS));
            firstStep.release();

            verify(cpu, after(100).times(1)).step();
            assertTrue(controller.isTimedRunning());
        }
    }

    @Test(timeout = 5000)
    public void pauseDuringATimedInstructionWaitsForItAndCancelsTheInterval() throws Exception {
        CPU cpu = mockCpu();
        CpuGate firstStep = new CpuGate(STATE_STOPPED_BREAK);
        when(cpu.step()).thenAnswer(call -> firstStep.hold()).thenReturn(STATE_STOPPED_BREAK);
        EmulationController controller = execution(cpu);
        try (controller; firstStep) {
            await(controller.step(1, TimeUnit.MILLISECONDS));
            firstStep.awaitEntered();
            CompletableFuture<CPU.RunState> paused = controller.pause();
            firstStep.awaitInterrupted();

            assertPending(paused);
            firstStep.release();

            assertEquals(STATE_STOPPED_BREAK, await(paused));
            assertFalse(controller.isTimedRunning());
            verify(cpu, after(100).times(1)).step();
        }
    }

    @Test(timeout = 5000)
    public void intervalStartsWhenTheSlowInstructionFinishes() throws Exception {
        CPU cpu = mockCpu();
        CpuGate slowStep = new CpuGate(STATE_STOPPED_BREAK);
        AtomicLong slowStepEnded = new AtomicLong();
        CompletableFuture<Long> nextStepStarted = new CompletableFuture<>();
        when(cpu.step()).thenAnswer(call -> {
            CPU.RunState state = slowStep.hold();
            slowStepEnded.set(System.nanoTime());
            return state;
        }).thenAnswer(call -> {
            nextStepStarted.complete(System.nanoTime());
            return STATE_STOPPED_NORMAL;
        });
        EmulationController controller = execution(cpu);
        try (controller; slowStep) {
            await(controller.step(200, TimeUnit.MILLISECONDS));
            slowStep.awaitEntered();
            verify(cpu, after(300).times(1)).step();
            slowStep.release();

            long gap = await(nextStepStarted) - slowStepEnded.get();
            assertTrue("The interval must follow the end of the slow instruction",
                    gap >= TimeUnit.MILLISECONDS.toNanos(200));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void savedAnnotationsLoadWithoutMemoryReadsAndStaySharedWithPlugins() throws Exception {
        Path computerPath = temporary.getRoot().toPath().resolve("computer.toml");
        try (ComputerConfig config = ComputerConfig.create("Test computer", computerPath)) {
            new DebuggerConfig(config.getConfig()).setAnnotations(List.of(new UserAnnotations.Entry(3, "saved label", "CODE")));
        }
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        MemoryContext<Byte> memoryContext = mock(MemoryContext.class);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(1, context(cpu), CPUContext.class);
        contexts.register(2, memoryContext, MemoryContext.class);
        ApplicationApiImpl api = api(contexts);

        try (VirtualComputer computer = TestComputer.of(ComputerConfig.load(computerPath),
                plugin("cpu", cpu), plugin("memory", mock(Memory.class)))) {
            computer.initialize(contexts);
            try (EmulationController emulation = EmulationController.create(computer, contexts, api)) {
                DebuggerSession debugger = emulation.getDebugger().orElseThrow();

                assertEquals("saved label", debugger.annotations().get(3).label);
                assertTrue(api.getAnnotations().at(3).stream().anyMatch(entry -> "saved label".equals(entry.text)));
                verify(memoryContext, never()).read(anyInt());
                verify(memoryContext, never()).read(anyInt(), anyInt());
                verify(memoryContext, never()).peek(anyInt());

                debugger.editAnnotations(annotations -> annotations.remove(annotations.get(3)));
                assertTrue("Debugger edits reach the plugin annotation API", api.getAnnotations().at(3).isEmpty());
            }
        }
    }

    @Test
    public void earlierBusContextCannotOverrideTheCpuProgramCounter() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        when(context(cpu).getInstructionLocation()).thenReturn(6);
        CPUContext busContext = mock(CPUContext.class);
        when(busContext.getInstructionLocation()).thenReturn(2);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(2, busContext, CPUContext.class);
        contexts.register(1, context(cpu), CPUContext.class);

        try (VirtualComputer computer = TestComputer.of(
                ComputerConfig.create("Test computer", temporary.getRoot().toPath().resolve("machine.toml")),
                plugin("cpu", cpu), plugin("bus", mock(Device.class)))) {
            ComputerConfig config = computer.getComputerConfig();
            config.setConnections(List.of(PluginConnection.create("cpu", "bus", true, List.of())));
            new DebuggerConfig(config.getConfig()).setBreakpoints(List.of(6));
            computer.initialize(contexts);
            try (EmulationController emulation = EmulationController.create(computer, contexts, api(contexts))) {
                DebuggerSession debugger = emulation.getDebugger().orElseThrow();

                assertSame(context(cpu), emulation.cpuContext());
                assertEquals(6, emulation.getInstructionLocation());
                assertTrue("The debugger stops at the CPU's program counter", debugger.beforeStep());
                assertEquals(OptionalInt.of(6), debugger.takeBreakpointHit());
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void inspectionFollowsTheCpuAddressMappingUntilTheMachineCloses() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        MemoryContext<Byte> backingMemory = mock(MemoryContext.class);
        AbstractMemoryContext<Byte> busMemory = mock(AbstractMemoryContext.class,
                withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
        when(backingMemory.peek(0)).thenReturn((byte) 0);
        when(backingMemory.peek(5)).thenReturn((byte) 42);
        doAnswer(call -> backingMemory.peek(5)).when(busMemory).peek(0);
        ComputerConfig config = mock(ComputerConfig.class);
        when(config.getConnections()).thenReturn(List.of(
                PluginConnection.create("cpu", "bus", true, List.of()),
                PluginConnection.create("bus", "memory", true, List.of())));
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(1, context(cpu), CPUContext.class);
        contexts.register(2, backingMemory, MemoryContext.class);
        contexts.register(3, busMemory, MemoryContext.class);

        try (VirtualComputer computer = TestComputer.of(config,
                plugin("cpu", cpu), plugin("memory", mock(Memory.class)), plugin("bus", mock(Device.class)))) {
            computer.initialize(contexts);
            EmulationController emulation = EmulationController.create(computer, contexts, api(contexts));
            try (emulation) {
                DebuggerSession debugger = emulation.getDebugger().orElseThrow();
                MemoryContext<?> inspection = emulation.getInspectionMemory().orElseThrow();

                assertSame("The debugger and windows share the CPU-visible memory", debugger.memory, inspection);
                assertEquals(Byte.valueOf((byte) 42), inspection.peek(0));
                verify(busMemory, never()).read(anyInt());
                long revision = debugger.memoryRevision();
                busMemory.notifyMemoryContentChanged(0);
                assertTrue(debugger.memoryRevision() > revision);

                emulation.close();
                long closedRevision = debugger.memoryRevision();
                busMemory.notifyMemoryContentChanged(0);
                assertEquals("Closing detaches the debugger from memory", closedRevision, debugger.memoryRevision());
            }
        }
    }

    @Test
    public void machineWithoutCpuHasNoDebuggerAndResetsItsOtherPlugins() throws Exception {
        Compiler compiler = mock(Compiler.class);
        Memory memory = mock(Memory.class);
        Device device = mock(Device.class);
        MemoryContext<?> memoryContext = mock(MemoryContext.class);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(3L, mock(MemoryContext.class), MemoryContext.class);
        contexts.register(2L, memoryContext, MemoryContext.class);

        try (VirtualComputer computer = TestComputer.of(mock(ComputerConfig.class),
                plugin("compiler", compiler), plugin("memory", memory), plugin("device", device))) {
            computer.initialize(contexts);
            EmulationController emulation = EmulationController.create(computer, contexts, api(contexts));
            try (emulation) {
                assertTrue(emulation.getDebugger().isEmpty());
                assertSame(memoryContext, emulation.getInspectionMemory().orElseThrow());
                assertEquals(-1, emulation.getInstructionLocation());

                await(emulation.reset());

                verify(compiler).reset();
                verify(memory).reset();
                verify(device).reset();
            }
            assertTrue("A closed machine accepts no more commands", emulation.isBusy());
        }
    }

    @Test
    public void cpuWithoutContextIsRejected() throws Exception {
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        try (VirtualComputer computer = TestComputer.of(mock(ComputerConfig.class), plugin("cpu", mockCpu()))) {
            computer.initialize(contexts);

            assertThrows(ContextNotFoundException.class, () -> EmulationController.create(computer, contexts, api(contexts)));
        }
    }

    private static void assertCpuStopStateWins(
            CPU.RunState cpuState, Function<EmulationController, CompletableFuture<CPU.RunState>> command) throws Exception {
        CpuGate gate = new CpuGate(cpuState);
        EmulationController controller = execution(cpuHeldBy(gate));
        try (controller; gate) {
            startHeld(controller, gate);
            CompletableFuture<CPU.RunState> stopped = command.apply(controller);
            gate.awaitInterrupted();
            gate.release();

            assertEquals(cpuState, await(stopped));
            assertEquals(cpuState, await(controller.runCompletion()));
            assertEquals(cpuState, controller.getRunState());
        }
    }

    private static void assertStepFailure(Exception failure, CPU.RunState expected) throws Exception {
        FailingStepCpu cpu = new FailingStepCpu(failure);
        List<CPU.RunState> cpuStates = new CopyOnWriteArrayList<>();
        List<CPU.RunState> hostStates = new CopyOnWriteArrayList<>();
        cpu.cpuContext().addCPUListener(new CPUContext.CPUListener() {
            @Override public void runStateChanged(CPU.RunState state) { cpuStates.add(state); }
            @Override public void internalStateChanged() { }
        });
        try (EmulationController controller = new EmulationController(cpu, cpu.cpuContext(), null, List.of())) {
            controller.addExecutionListener(hostStates::add);

            assertSame(failure, assertThrows(ExecutionException.class, () -> await(controller.step())).getCause());
            assertEquals(List.of(STATE_RUNNING, expected), cpuStates);
            assertEquals(cpuStates, hostStates);
        }
    }

    private static CPU cpuHeldBy(CpuGate gate) throws Exception {
        CPU cpu = mockCpu();
        when(cpu.execute()).thenAnswer(call -> gate.hold());
        return cpu;
    }

    private static void startHeld(EmulationController controller, CpuGate gate) throws Exception {
        await(controller.start());
        gate.awaitEntered();
    }

    /** Starts timed stepping with an interval no test outlives, and waits until its first instruction finishes. */
    private static void startDayLongTimedRun(EmulationController controller) throws Exception {
        CountDownLatch stepped = new CountDownLatch(1);
        Consumer<CPU.RunState> listener = state -> { if (state != STATE_RUNNING) stepped.countDown(); };
        controller.addExecutionListener(listener);
        try {
            await(controller.step(1, TimeUnit.DAYS));
            assertTrue(stepped.await(2, TimeUnit.SECONDS));
            assertTrue(controller.isTimedRunning());
        } finally {
            controller.removeExecutionListener(listener);
        }
    }

    private static CompiledProgram<?> programAt(int address) {
        return new CompiledProgram<>(new ByteCode(address, new byte[] {0x76}), OptionalInt.of(address),
                List.of(), Map.of(), List.of());
    }

    private static ApplicationApiImpl api(ContextPoolImpl contexts) {
        return new ApplicationApiImpl(contexts, mock(Dialogs.class), null);
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(2, TimeUnit.SECONDS);
    }

    private static void assertPending(CompletableFuture<?> future) {
        assertThrows(TimeoutException.class, () -> future.get(100, TimeUnit.MILLISECONDS));
    }

    private static void assertRejected(CompletableFuture<?> future) {
        ExecutionException rejection = assertThrows(ExecutionException.class, () -> await(future));
        assertTrue(rejection.getCause() instanceof IllegalStateException);
    }

    private static final class FailingStepCpu extends AbstractCPU {
        private final Exception failure;
        private final AbstractCPUContext context = new AbstractCPUContext() {
            @Override public String getName() { return "Test CPU"; }
            @Override public boolean isPassedCyclesSupported() { return false; }
        };

        FailingStepCpu(Exception failure) {
            super(0, mock(ApplicationApi.class), PluginSettings.UNAVAILABLE);
            this.failure = failure;
        }

        @Override protected AbstractCPUContext cpuContext() { return context; }
        @Override protected RunState stepInternal() throws Exception { throw failure; }
        @Override protected RunState executeInternal() { throw new UnsupportedOperationException(); }
        @Override protected void resetInternal(int location) { }
        @Override protected boolean setInstructionLocationInternal(int location) { return false; }
        @Override protected void destroyInternal() { }
        @Override public JPanel getStatusPanel() { return null; }
        @Override public int getAddressSpaceSize() { return 1; }
        @Override public Decoder getDecoder() { return null; }
    }
}
