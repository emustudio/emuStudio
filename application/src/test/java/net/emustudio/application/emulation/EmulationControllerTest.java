/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.InOrder;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static net.emustudio.application.virtualcomputer.TestPlugins.apiFactory;
import static net.emustudio.application.virtualcomputer.TestPlugins.computer;
import static net.emustudio.emulib.plugin.cpu.CPU.RunState.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class EmulationControllerTest {
    private static final byte LOAD = 0x3E; // mvi a, n
    private static final byte HALT = 0x76; // hlt

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final EmulationController controller = new EmulationController();
    private final AnnotationStore annotations = new AnnotationStore();
    private VirtualComputer computer;
    private CPUContext cpuContext;

    @After
    public void tearDown() {
        controller.close();
        if (computer != null) {
            computer.close();
        }
    }

    /**
     * Starts the test computer with a program at the address 0.
     */
    @SuppressWarnings("unchecked")
    private void startComputer(byte... program) throws Exception {
        computer = VirtualComputer.create(computer(folder.getRoot().toPath()), apiFactory(controller, annotations, new DebuggingImpl(annotations)), RunMode.GUI);
        computer.initialize();
        CPU cpu = computer.getCPU().orElseThrow();
        cpuContext = computer.findContext(cpu, CPUContext.class).orElseThrow();
        MemoryContext<Byte> memory = computer.findContext(computer.getMemory().orElseThrow(), MemoryContext.class)
                .orElseThrow();
        Byte[] cells = new Byte[program.length];
        for (int i = 0; i < program.length; i++) {
            cells[i] = program[i];
        }
        memory.write(0, cells);

        controller.attach(cpu, computer.getMemory().orElseThrow(), computer.getDevices());
        get(controller.reset());
    }

    /**
     * @return program which never ends; it loads the register again and again
     */
    private static byte[] endlessProgram() {
        byte[] program = new byte[0x10000];
        Arrays.fill(program, LOAD);
        return program;
    }

    private static void get(Future<?> future) throws Exception {
        future.get(5, TimeUnit.SECONDS);
    }

    private static Throwable failureOf(Future<?> future) throws Exception {
        try {
            future.get(5, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            return e.getCause();
        }
        throw new AssertionError("The command did not fail");
    }

    private void awaitState(CPU.RunState expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (controller.getRunState() != expected) {
            if (System.nanoTime() > deadline) {
                fail("The state is " + controller.getRunState() + ", not " + expected);
            }
            Thread.sleep(1);
        }
    }

    @Test
    public void testCommandsFailBeforeComputerIsAttached() throws Exception {
        assertTrue(failureOf(controller.start()) instanceof IllegalStateException);
        assertTrue(failureOf(controller.reset()) instanceof IllegalStateException);
    }

    @Test
    public void testRunsProgramUntilItHalts() throws Exception {
        startComputer(LOAD, (byte) 42, HALT);

        get(controller.start());

        awaitState(STATE_STOPPED_NORMAL);
        assertEquals(3, cpuContext.getInstructionLocation());
    }

    @Test
    public void testBreakpointAddedWhileCpuRunsStopsIt() throws Exception {
        startComputer(endlessProgram());
        get(controller.start());
        awaitState(STATE_RUNNING);

        annotations.setUserBreakpoint(0x1234, true);

        awaitState(STATE_STOPPED_BREAK);
        assertEquals(0x1234, cpuContext.getInstructionLocation());
    }

    @Test
    public void testPausesAndStopsRunningCpu() throws Exception {
        startComputer(endlessProgram());

        get(controller.start());
        assertEquals(STATE_RUNNING, controller.getRunState());

        get(controller.pause());
        assertEquals(STATE_STOPPED_BREAK, controller.getRunState());

        get(controller.stop());
        assertEquals(STATE_STOPPED_NORMAL, controller.getRunState());
    }

    @Test
    public void testPauseRightAfterStartIsNotLost() throws Exception {
        startComputer(endlessProgram());

        for (int i = 0; i < 50; i++) {
            controller.start();
            get(controller.pause());
            assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
        }
    }

    @Test
    public void testPauseEndsTimedRunDuringTheDelay() throws Exception {
        startComputer(endlessProgram());

        for (int run = 1; run <= 2; run++) {
            get(controller.startTimed(1, TimeUnit.HOURS));
            assertTrue(controller.isTimedRunning());

            get(controller.pause());

            assertFalse(controller.isTimedRunning());
            assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
            assertEquals(2 * run, cpuContext.getInstructionLocation());
        }
    }

    @Test
    public void testStepExecutesOneInstruction() throws Exception {
        startComputer(LOAD, (byte) 1, LOAD, (byte) 2, HALT);

        get(controller.step());

        assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
        assertEquals(2, cpuContext.getInstructionLocation());
    }

    @Test
    public void testResetCpuMovesToTheAddress() throws Exception {
        startComputer(LOAD, (byte) 1, LOAD, (byte) 2, HALT);
        get(controller.step());

        get(controller.resetCpu(4));
        assertEquals(4, cpuContext.getInstructionLocation());

        get(controller.reset());
        assertEquals(0, cpuContext.getInstructionLocation());
    }

    @Test
    public void testCannotJumpWhileRunning() throws Exception {
        startComputer(endlessProgram());
        get(controller.start());

        assertTrue(failureOf(controller.setInstructionLocation(0)) instanceof IllegalStateException);

        get(controller.pause());
        get(controller.setInstructionLocation(4));
        assertEquals(4, cpuContext.getInstructionLocation());
    }

    @Test
    public void testCpuCannotStartUntilTheChangeIsDone() throws Exception {
        startComputer(endlessProgram());
        get(controller.start());
        CountDownLatch changing = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);

        Future<Void> change = controller.changePaused(() -> {
            changing.countDown();
            finish.await();
            return null;
        });
        assertTrue(changing.await(5, TimeUnit.SECONDS));
        Future<Void> start = controller.start();

        assertThrows(TimeoutException.class, () -> start.get(100, TimeUnit.MILLISECONDS));
        assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
        finish.countDown();
        get(change);
        get(start);
        assertEquals(STATE_RUNNING, controller.getRunState());
    }

    @Test
    public void testCloseStopsRunningCpu() throws Exception {
        startComputer(endlessProgram());
        List<CPU.RunState> cpuStates = new CopyOnWriteArrayList<>();
        cpuContext.addCPUListener(new CPUListener() {
            @Override
            public void runStateChanged(CPU.RunState state) {
                cpuStates.add(state);
            }
        });
        get(controller.start());

        controller.close();

        assertEquals(STATE_STOPPED_NORMAL, cpuStates.get(cpuStates.size() - 1));
        assertTrue(failureOf(controller.start()) instanceof IllegalStateException);
    }

    @Test
    public void testFailingCpuEndsTheRun() throws Exception {
        CPU cpu = mock(CPU.class);
        when(cpu.run()).thenThrow(new IllegalStateException("broken"));
        controller.attach(cpu, null, List.of());

        get(controller.start());
        awaitState(STATE_STOPPED_NORMAL);

        get(controller.reset());
        assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
    }

    @Test
    public void testCommandsRunInTheOrderTheyWereGiven() throws Exception {
        startComputer(LOAD, (byte) 1, LOAD, (byte) 2, LOAD, (byte) 3, LOAD, (byte) 4, HALT);

        controller.step();
        controller.resetCpu(4);
        get(controller.step());

        assertEquals(6, cpuContext.getInstructionLocation());
    }

    @Test
    public void testResetStartsTheCpuAtTheProgramStart() throws Exception {
        CPU cpu = mock(CPU.class);
        Memory memory = mock(Memory.class);
        Device device = mock(Device.class);
        controller.attach(cpu, memory, List.of(device));

        controller.setProgramStart(0x100);
        get(controller.reset());

        InOrder order = inOrder(memory, cpu, device);
        order.verify(memory).reset();
        order.verify(cpu).reset(0x100);
        order.verify(device).reset();
    }

    @Test
    public void testCommandGivenFromTheEmulationThread() throws Exception {
        CountDownLatch stopRequested = new CountDownLatch(1);
        CompletableFuture<Future<Void>> reset = new CompletableFuture<>();
        CPU cpu = mock(CPU.class);
        doAnswer(invocation -> {
            stopRequested.countDown();
            return null;
        }).when(cpu).stop();
        when(cpu.run()).thenAnswer(invocation -> {
            reset.complete(controller.reset());
            return stopRequested.await(5, TimeUnit.SECONDS) ? STATE_STOPPED_NORMAL : STATE_STOPPED_BREAK;
        });
        controller.attach(cpu, null, List.of());

        get(controller.start());
        get(reset.get(5, TimeUnit.SECONDS));

        verify(cpu).reset(0);
        assertEquals(STATE_STOPPED_BREAK, controller.getRunState());
    }

    @Test
    public void testFailingStepFailsTheCommand() throws Exception {
        CPU cpu = mock(CPU.class);
        when(cpu.step()).thenThrow(new IllegalStateException("broken"));
        controller.attach(cpu, null, List.of());

        assertEquals("broken", failureOf(controller.step()).getMessage());
        assertEquals(STATE_STOPPED_NORMAL, controller.getRunState());
    }

    @Test
    public void testStopReachesCpuWhileEarlierPauseWaits() throws Exception {
        CountDownLatch stopRequested = new CountDownLatch(1);
        CPU cpu = mock(CPU.class);
        doAnswer(invocation -> {
            stopRequested.countDown();
            return null;
        }).when(cpu).stop();
        // the CPU ignores pause, e.g. in a long instruction
        when(cpu.run()).thenAnswer(invocation ->
                stopRequested.await(30, TimeUnit.SECONDS) ? STATE_STOPPED_NORMAL : STATE_STOPPED_BREAK
        );
        controller.attach(cpu, null, List.of());
        get(controller.start());

        Future<Void> pause = controller.pause();
        get(controller.stop());

        assertTrue(pause.isDone());
        assertEquals(STATE_STOPPED_NORMAL, controller.getRunState());
    }

    @Test
    public void testCloseStopsCpuStartedByQueuedCommands() throws Exception {
        startComputer(endlessProgram());
        get(controller.start());

        controller.reset();
        controller.start();
        controller.close();

        assertEquals(STATE_STOPPED_NORMAL, cpuContext.getRunState());
    }
}
