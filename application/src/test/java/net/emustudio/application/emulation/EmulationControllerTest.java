/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import org.junit.Test;

import javax.swing.JPanel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static net.emustudio.application.TestCpu.mockCpu;
import static net.emustudio.emulib.plugin.cpu.CPU.RunState.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class EmulationControllerTest {

    @Test(timeout = 5000)
    public void executionListenersObservePublishedStateWithoutADebuggerAndCanUnsubscribe() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.step()).thenReturn(STATE_STOPPED_BREAK);
        try (EmulationController controller = controller(cpu)) {
            List<CPU.RunState> observed = new CopyOnWriteArrayList<>();
            java.util.function.Consumer<CPU.RunState> listener = state -> {
                assertEquals(state, controller.getRunState());
                if (state == STATE_STOPPED_BREAK) assertFalse(controller.isBusy());
                observed.add(state);
            };
            controller.addExecutionListener(listener);

            await(controller.step());

            assertEquals(List.of(STATE_RUNNING, STATE_STOPPED_BREAK), observed);
            controller.removeExecutionListener(listener);
            await(controller.step());
            assertEquals(List.of(STATE_RUNNING, STATE_STOPPED_BREAK), observed);
        }
    }

    @Test(timeout = 5000)
    public void startAcknowledgesRunningBeforeExecutionExits() throws Exception {
        CPU cpu = mockCpu();
        RunGate gate = new RunGate(STATE_STOPPED_NORMAL);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        EmulationController controller = controller(cpu);

        try {
            assertEquals(STATE_RUNNING, await(controller.start()));
            gate.awaitEntered();

            assertFalse(controller.runCompletion().isDone());
            assertEquals(STATE_RUNNING, controller.getRunState());
            assertFalse(controller.isBusy());
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void pauseWaitsForActualExecutionExitBeforePublishingPaused() throws Exception {
        CPU cpu = mockCpu();
        RunGate gate = new RunGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        EmulationController controller = controller(cpu);
        AtomicBoolean prematureNotification = new AtomicBoolean();
        controller.cpuContext().addCPUListener(listener(state -> {
            if (state == STATE_STOPPED_BREAK && !gate.exited.get()) prematureNotification.set(true);
        }));

        try {
            await(controller.start());
            gate.awaitEntered();
            CompletableFuture<CPU.RunState> paused = controller.pause();
            gate.awaitInterrupted();

            assertPending(paused);
            assertEquals(STATE_RUNNING, controller.getRunState());
            assertTrue(controller.isBusy());
            gate.release.countDown();

            assertEquals(STATE_STOPPED_BREAK, await(paused));
            assertFalse(prematureNotification.get());
            assertFalse(controller.isBusy());
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void resetRemainsPendingAndResetsMemoryDevicesThenCpuAfterExit() throws Exception {
        CPU cpu = mockCpu();
        Memory memory = mock(Memory.class);
        Device device = mock(Device.class);
        RunGate gate = new RunGate(STATE_RUNNING);
        List<String> order = new CopyOnWriteArrayList<>();
        when(cpu.execute()).thenAnswer(call -> {
            CPU.RunState result = gate.run();
            order.add("exit");
            return result;
        });
        doAnswer(call -> { order.add("memory"); return null; }).when(memory).reset();
        doAnswer(call -> { order.add("device"); return null; }).when(device).reset();
        doAnswer(call -> { order.add("cpu"); return null; }).when(cpu).reset(123);
        EmulationController controller = new EmulationController(cpu, net.emustudio.application.TestCpu.context(cpu), memory, List.of(device), null);

        try {
            await(controller.start());
            gate.awaitEntered();
            CompletableFuture<CPU.RunState> reset = controller.reset(123);
            gate.awaitInterrupted();

            assertPending(reset);
            assertTrue(order.isEmpty());
            gate.release.countDown();

            assertEquals(STATE_STOPPED_BREAK, await(reset));
            assertEquals(List.of("exit", "memory", "device", "cpu"), order);
            assertFalse(controller.isBusy());
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void stoppingRejectsNewMutationsWithoutRunningThemLater() throws Exception {
        CPU cpu = mockCpu();
        RunGate gate = new RunGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        AtomicBoolean edited = new AtomicBoolean();
        EmulationController controller = controller(cpu);

        try {
            await(controller.start());
            gate.awaitEntered();
            CompletableFuture<CPU.RunState> paused = controller.pause();
            gate.awaitInterrupted();

            assertRejected(controller.start());
            assertRejected(controller.step());
            assertRejected(controller.reset());
            assertRejected(controller.mutate(() -> edited.set(true)));
            gate.release.countDown();
            await(paused);

            assertFalse(edited.get());
            verify(cpu, never()).step();
            verify(cpu, never()).reset();
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void cpuOnlyResetWaitsForExecutionExitAndPreservesMemoryAndIo() throws Exception {
        CPU cpu = mockCpu();
        Memory memory = mock(Memory.class);
        Device device = mock(Device.class);
        RunGate gate = new RunGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        try (EmulationController controller = new EmulationController(
                cpu, net.emustudio.application.TestCpu.context(cpu), memory, List.of(device))) {
            try {
                await(controller.start());
                gate.awaitEntered();
                CompletableFuture<CPU.RunState> reset = controller.resetCpu(0x1234);
                gate.awaitInterrupted();
                assertPending(reset);
                verify(cpu, never()).reset(anyInt());
                gate.release.countDown();
                assertEquals(STATE_STOPPED_BREAK, await(reset));
                verify(cpu).reset(0x1234);
                verifyNoInteractions(memory, device);
                await(controller.resetDevices());
                verify(device).reset();
                verifyNoInteractions(memory);
            } finally {
                gate.release.countDown();
            }
        }
    }

    @Test(timeout = 5000)
    public void naturalHaltWinsRaceWithPause() throws Exception {
        assertTerminalResultWins(STATE_STOPPED_NORMAL, false);
    }

    @Test(timeout = 5000)
    public void instructionFailureWinsRaceWithStop() throws Exception {
        assertTerminalResultWins(STATE_STOPPED_BAD_INSTR, true);
    }

    @Test(timeout = 5000)
    public void addressFailureWinsRaceWithPause() throws Exception {
        assertTerminalResultWins(STATE_STOPPED_ADDR_FALLOUT, false);
    }

    @Test(timeout = 5000)
    public void naturalBreakpointWinsRaceWithStop() throws Exception {
        assertTerminalResultWins(STATE_STOPPED_BREAK, true);
    }

    @Test(timeout = 5000)
    public void resetDuringManualInstructionWaitsForExitEvenWhenCallerCancelsView() throws Exception {
        CPU cpu = mockCpu();
        RunGate gate = new RunGate(STATE_STOPPED_BREAK);
        when(cpu.step()).thenAnswer(call -> gate.run());
        EmulationController controller = controller(cpu);

        try {
            CompletableFuture<CPU.RunState> step = controller.step();
            gate.awaitEntered();
            assertTrue(controller.isBusy());
            CompletableFuture<CPU.RunState> reset = controller.reset();
            gate.awaitInterrupted();
            reset.cancel(true);
            CompletableFuture<Void> closed = controller.closeAsync();

            assertPending(closed);
            verify(cpu, never()).reset();
            gate.release.countDown();
            await(step);
            await(closed);

            verify(cpu).reset();
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void cancelledCloseViewCannotAcknowledgeExecutionExit() throws Exception {
        CPU cpu = mockCpu();
        RunGate gate = new RunGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        EmulationController controller = controller(cpu);

        try {
            await(controller.start());
            gate.awaitEntered();
            CompletableFuture<Void> abandoned = controller.closeAsync();
            gate.awaitInterrupted();
            abandoned.cancel(true);
            CompletableFuture<Void> actualClose = controller.closeAsync();

            assertPending(actualClose);
            assertFalse(gate.exited.get());
            gate.release.countDown();
            await(actualClose);

            assertTrue(gate.exited.get());
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void thrownFailureCompletesRunExceptionallyAndStillAllowsReset() throws Exception {
        CPU cpu = mockCpu();
        IllegalStateException failure = new IllegalStateException("broken instruction");
        when(cpu.execute()).thenThrow(failure);

        try (EmulationController controller = controller(cpu)) {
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

    private void assertStepFailure(Exception failure, CPU.RunState expected) throws Exception {
        FailingStepCpu cpu = new FailingStepCpu(failure);
        List<CPU.RunState> cpuStates = new ArrayList<>();
        List<CPU.RunState> hostStates = new ArrayList<>();
        cpu.cpuContext().addCPUListener(listener(cpuStates::add));
        try (EmulationController controller = new EmulationController(cpu, cpu.cpuContext(), null, List.of())) {
            controller.addExecutionListener(hostStates::add);

            assertSame(failure, assertThrows(ExecutionException.class, () -> await(controller.step())).getCause());
            assertEquals(List.of(STATE_RUNNING, expected), cpuStates);
            assertEquals(cpuStates, hostStates);
        }
    }

    @Test(timeout = 5000)
    public void immediatePauseAfterStartDoesNotLoseInterruption() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.execute()).thenAnswer(call -> {
            while (!Thread.currentThread().isInterrupted()) Thread.yield();
            return STATE_RUNNING;
        });

        try (EmulationController controller = controller(cpu)) {
            await(controller.start());

            assertEquals(STATE_STOPPED_BREAK, await(controller.pause()));
            assertEquals(STATE_STOPPED_BREAK, await(controller.runCompletion()));
        }
    }

    @Test(timeout = 5000)
    public void cancelledRunFutureDoesNotPretendExecutionExited() throws Exception {
        CPU cpu = mockCpu();
        RunGate gate = new RunGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        EmulationController controller = controller(cpu);

        try {
            await(controller.start());
            gate.awaitEntered();
            assertTrue(controller.runCompletion().cancel(true));

            CompletableFuture<CPU.RunState> paused = controller.pause();
            gate.awaitInterrupted();
            assertPending(paused);
            assertFalse(gate.exited.get());
            gate.release.countDown();

            assertEquals(STATE_STOPPED_BREAK, await(paused));
            assertFalse(controller.isBusy());
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void closeRemainsPendingUntilExecutionAndPendingResetFinish() throws Exception {
        CPU cpu = mockCpu();
        Memory memory = mock(Memory.class);
        RunGate gate = new RunGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        EmulationController controller = new EmulationController(cpu, net.emustudio.application.TestCpu.context(cpu), memory, List.of(), null);

        try {
            await(controller.start());
            gate.awaitEntered();
            CompletableFuture<CPU.RunState> reset = controller.reset();
            gate.awaitInterrupted();
            CompletableFuture<Void> closed = controller.closeAsync();

            assertPending(closed);
            assertRejected(controller.step());
            verify(memory, never()).reset();
            verify(cpu, never()).destroy();
            gate.release.countDown();

            assertEquals(STATE_STOPPED_BREAK, await(reset));
            await(closed);
            verify(memory).reset();
            verify(cpu).reset();
            verify(cpu, never()).destroy();
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void stepAndPausedEditRunOnSameCpuWorkerAndPublishBeforeCompletion() throws Exception {
        CPU cpu = mockCpu();
        AtomicReference<Thread> stepThread = new AtomicReference<>();
        AtomicReference<Thread> editThread = new AtomicReference<>();
        AtomicBoolean busyDuringEdit = new AtomicBoolean();
        when(cpu.step()).thenAnswer(call -> {
            stepThread.set(Thread.currentThread());
            return STATE_RUNNING;
        });

        try (EmulationController controller = controller(cpu)) {
            assertEquals(STATE_STOPPED_BREAK, await(controller.step()));
            assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
            await(controller.mutate(() -> {
                editThread.set(Thread.currentThread());
                busyDuringEdit.set(controller.isBusy());
            }));

            assertSame(stepThread.get(), editThread.get());
            assertEquals("machine-cpu", editThread.get().getName());
            assertTrue(busyDuringEdit.get());
            assertFalse(controller.isBusy());
            assertEquals(0, controller.getInstructionLocation());
        }
    }

    @Test(timeout = 5000)
    public void throwingListenerCannotStrandCommandCompletion() throws Exception {
        CPU cpu = mockCpu();
        when(cpu.step()).thenReturn(STATE_STOPPED_BREAK);

        try (EmulationController controller = controller(cpu)) {
            controller.cpuContext().addCPUListener(listener(state -> { throw new IllegalStateException("observer failed"); }));

            assertEquals(STATE_STOPPED_BREAK, await(controller.step()));
            assertEquals(STATE_STOPPED_BREAK, await(controller.reset()));
        }
    }

    @Test(timeout = 5000)
    public void failedPausedEditPreservesRunStateAndAllowsAnotherEdit() throws Exception {
        CPU cpu = mockCpu();
        IllegalArgumentException failure = new IllegalArgumentException("register value outside range");
        AtomicBoolean edited = new AtomicBoolean();

        try (EmulationController controller = controller(cpu)) {
            CompletableFuture<Void> rejected = controller.mutate(() -> { throw failure; });

            assertSame(failure, assertThrows(ExecutionException.class, () -> await(rejected)).getCause());
            assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
            assertFalse(controller.isBusy());
            await(controller.mutate(() -> edited.set(true)));
            assertTrue(edited.get());
        }
    }

    private void assertTerminalResultWins(CPU.RunState terminal, boolean stop) throws Exception {
        CPU cpu = mockCpu();
        RunGate gate = new RunGate(terminal);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        EmulationController controller = controller(cpu);

        try {
            await(controller.start());
            gate.awaitEntered();
            CompletableFuture<CPU.RunState> stopped = stop ? controller.stop() : controller.pause();
            gate.awaitInterrupted();
            gate.release.countDown();

            assertEquals(terminal, await(stopped));
            assertEquals(terminal, await(controller.runCompletion()));
            assertEquals(terminal, controller.getRunState());
        } finally {
            gate.release.countDown();
            await(controller.closeAsync());
        }
    }

    @Test(timeout = 5000)
    public void loadWaitsForExecutionExitBeforeWritingMemory() throws Exception {
        CPU cpu = mockCpu();
        RunGate gate = new RunGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.run());
        CompiledProgram<?> program = compiledProgramAt(0xc000);
        Runnable writeMemory = mock(Runnable.class);
        Compiler compiler = mock(Compiler.class);

        try (EmulationController controller = new EmulationController(
                cpu, net.emustudio.application.TestCpu.context(cpu), null, List.of(), compiler)) {
            try {
                await(controller.start());
                gate.awaitEntered();
                CompletableFuture<EmulationController.LoadOutcome> load = controller.loadProgram(program, writeMemory, null);
                gate.awaitInterrupted();
                assertPending(load);
                verifyNoInteractions(writeMemory);

                gate.release.countDown();
                assertEquals(EmulationController.LoadOutcome.LOADED, await(load));
                var order = inOrder(writeMemory, cpu);
                order.verify(writeMemory).run();
                order.verify(cpu).reset(0xc000);
            } finally {
                gate.release.countDown();
            }
        }
    }

    @Test(timeout = 5000)
    public void recoverableFailureInAQueuedLoadAllowsRetryForTheSameSnapshot() throws Exception {
        CPU cpu = mockCpu();
        CompiledProgram<?> firstProgram = compiledProgramAt(0x10);
        CompiledProgram<?> retryProgram = compiledProgramAt(0x20);
        CountDownLatch resetStarted = new CountDownLatch(1);
        CountDownLatch finishReset = new CountDownLatch(1);
        doAnswer(call -> {
            resetStarted.countDown();
            assertTrue(finishReset.await(2, TimeUnit.SECONDS));
            return null;
        }).when(cpu).reset(0x10);
        LinkageError failure = new LinkageError("Memory plugin load failed");
        Compiler compiler = mock(Compiler.class);
        Runnable writeMemory = mock(Runnable.class);
        doThrow(failure).doNothing().when(writeMemory).run();

        try (EmulationController controller = new EmulationController(
                cpu, net.emustudio.application.TestCpu.context(cpu), null, List.of(), compiler)) {
            CompletableFuture<EmulationController.LoadOutcome> firstLoad = controller.loadProgram(firstProgram, () -> {}, null);
            try {
                assertTrue(resetStarted.await(2, TimeUnit.SECONDS));
                CompletableFuture<EmulationController.LoadOutcome> queued = controller.loadProgram(retryProgram, writeMemory, null);

                // This command executes after the second load request has reached the queue.
                assertThrows(ExecutionException.class, () -> await(controller.start()));
                finishReset.countDown();

                assertEquals(EmulationController.LoadOutcome.LOADED, await(firstLoad));
                assertSame(failure, assertThrows(ExecutionException.class, () -> await(queued)).getCause());
                verify(cpu, never()).reset(0x20);

                EmulationController.LoadOutcome retried = await(controller.loadProgram(retryProgram, writeMemory, null));

                assertEquals(EmulationController.LoadOutcome.LOADED, retried);
                verify(cpu).reset(0x20);
            } finally {
                finishReset.countDown();
            }
        }
    }

    private static CompiledProgram<?> compiledProgramAt(int address) {
        return new CompiledProgram<>(new ByteCode(address, new byte[] {0x76}), OptionalInt.of(address),
                List.of(), Map.of(), SourceCodePosition.ColumnUnit.UNKNOWN, List.of());
    }

    static EmulationController controller(CPU cpu) {
        return new EmulationController(cpu, net.emustudio.application.TestCpu.context(cpu), null, List.of(), null);
    }

    static CPUContext.CPUListener listener(java.util.function.Consumer<CPU.RunState> changed) {
        return new CPUContext.CPUListener() {
            @Override public void runStateChanged(CPU.RunState state) { changed.accept(state); }
            @Override public void internalStateChanged() { }
        };
    }

    static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(2, TimeUnit.SECONDS);
    }

    static void assertPending(CompletableFuture<?> future) {
        assertThrows(TimeoutException.class, () -> future.get(100, TimeUnit.MILLISECONDS));
        assertFalse(future.isDone());
    }

    static void assertRejected(CompletableFuture<?> future) throws Exception {
        assertTrue(assertThrows(ExecutionException.class, () -> await(future)).getCause() instanceof IllegalStateException);
    }

    private static final class FailingStepCpu extends AbstractCPU {
        private final Exception failure;
        private final AbstractCPUContext context = new AbstractCPUContext() {
        @Override
        public String getName() {
            return "Test CPU";
        }

            @Override public boolean isPassedCyclesSupported() { return false; }
        };

        FailingStepCpu(Exception failure) {
            super(0, mock(ApplicationApi.class), PluginSettings.UNAVAILABLE);
            this.failure = failure;
        }

        @Override protected AbstractCPUContext cpuContext() { return context; }
        @Override protected RunState stepInternal() throws Exception { throw failure; }
        @Override protected RunState executeInternal() { throw new UnsupportedOperationException(); }
        @Override protected void resetInternal(int location) {}
        @Override protected boolean setInstructionLocationInternal(int location) { return false; }
        @Override protected void destroyInternal() {}
        @Override public JPanel getStatusPanel() { return null; }
        @Override public int getAddressSpaceSize() { return 1; }
        @Override public Decoder getDecoder() { return null; }
    }

    static final class RunGate {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch interrupted = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicBoolean exited = new AtomicBoolean();
        private final CPU.RunState result;

        RunGate(CPU.RunState result) { this.result = result; }

        CPU.RunState run() {
            entered.countDown();
            while (true) {
                try {
                    release.await();
                    exited.set(true);
                    return result;
                } catch (InterruptedException ignored) { interrupted.countDown(); }
            }
        }

        void awaitEntered() throws InterruptedException { assertTrue(entered.await(2, TimeUnit.SECONDS)); }
        void awaitInterrupted() throws InterruptedException { assertTrue(interrupted.await(2, TimeUnit.SECONDS)); }
    }
}
