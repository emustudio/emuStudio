/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.application.TestCompilation;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.compilation.ProgramLoadTarget;
import net.emustudio.application.compilation.PublishedProgram;

import static net.emustudio.application.TestCpu.mockCpu;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.DebuggerTestMachine;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import org.mockito.InOrder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

public class AutomationTest {
    private static final AppSettings NO_GUI_SETTINGS = new AppSettings(Config.inMemory(), true);

    private final Runnable writeMemory = mock(Runnable.class);
    private final CompiledProgram<ByteCode> program = new CompiledProgram<>(new ByteCode(0x10, new byte[]{0x76}),
            OptionalInt.empty(), List.of(), Map.of(), List.of());
    private Compiler compiler;
    private CPU cpu;
    private Dialogs dialogs;
    private Path input;
    private final List<EmulationController> executions = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        compiler = mock(Compiler.class);
        cpu = mockCpu();
        when(cpu.execute()).thenReturn(CPU.RunState.STATE_STOPPED_NORMAL);
        dialogs = mock(Dialogs.class);
        input = Files.createTempFile("automation", ".asm");
    }

    @After
    public void tearDown() throws Exception {
        for (EmulationController execution : executions) execution.close();
        Files.deleteIfExists(input);
    }

    @Test(expected = AutomationException.class)
    public void constructorRejectsMissingInputFile() throws Exception {
        automation(mockComputer(), Path.of("missing-" + System.nanoTime() + ".asm"), NO_GUI_SETTINGS, 10, null);
    }

    @Test
    public void runReportsCompilationFailureAndSkipsCpuExecution() throws Exception {
        stubCompilation(CompilerMessage.Type.ERROR, "Broken source");

        automation(mockComputer(compiler, cpu), input, NO_GUI_SETTINGS, 50, null).run();

        verify(cpu, never()).reset();
        verify(cpu, never()).execute();
        verify(dialogs).showError("Error during automation. Please consult log file for details.", "Emulation automation");
    }

    @Test
    public void automationLoadsBeforeResettingAndRunningAtTheStartOverride() throws Exception {
        stubCompilation(CompilerMessage.Type.INFO, "Compiled");
        stubCpuExecution(CPU.RunState.STATE_STOPPED_NORMAL);
        when(net.emustudio.application.TestCpu.context(cpu).getInstructionLocation()).thenReturn(0x1234);
        Device device = mockIdleDevice();
        Machine computer = mockComputer(compiler, cpu, mock(Memory.class), List.of(device));
        Automation automation = automation(computer, input, NO_GUI_SETTINGS, 200, 0x20);

        automation.run();

        InOrder lifecycle = inOrder(writeMemory, cpu);
        lifecycle.verify(writeMemory).run();
        lifecycle.verify(cpu).reset(0x20);
        lifecycle.verify(cpu).execute();
        verify(device, never()).showGUI(null);
        verify(dialogs, never()).showError(anyString(), anyString());
    }

    @Test
    public void runAcceptsWarningsAndStartsAtZeroWhenBuildHasNoEntryPoint() throws Exception {
        stubCompilation(CompilerMessage.Type.WARNING, "Careful");
        stubCpuExecution(CPU.RunState.STATE_STOPPED_BREAK);
        when(net.emustudio.application.TestCpu.context(cpu).getInstructionLocation()).thenReturn(0x0088);

        automation(mockComputer(compiler, cpu), input, NO_GUI_SETTINGS, 200, null).run();

        verify(cpu).reset(0);
        verify(cpu).execute();
        verify(dialogs, never()).showError(anyString(), anyString());
    }

    @Test
    public void successfulBuildWithoutCompatibleMemoryDoesNotRunTheCpu() throws Exception {
        stubCompilation(CompilerMessage.Type.INFO, "Compiled");
        Machine computer = mockComputer(compiler, cpu);
        doAnswer(call -> TestCompilation.compile(call)
                .thenApply(ignored -> Optional.of(new PublishedProgram(program, List.of()))))
                .when(computer.compilation).compileAsync(any(), any(), any());
        Automation automation = automation(computer, input, NO_GUI_SETTINGS, 200, null);

        automation.run();

        verify(cpu, never()).reset(anyInt());
        verify(cpu, never()).execute();
        verify(dialogs).showError("Error during automation. Please consult log file for details.", "Emulation automation");
    }

    @Test
    public void runWithoutInputSkipsCompilation() throws Exception {
        stubCpuExecution(CPU.RunState.STATE_STOPPED_NORMAL);
        when(net.emustudio.application.TestCpu.context(cpu).getInstructionLocation()).thenReturn(0x0042);
        Compiler unusedCompiler = mock(Compiler.class);

        automation(mockComputer(unusedCompiler, cpu), null, NO_GUI_SETTINGS, 20, null).run();

        verify(cpu).reset();
        verify(cpu).execute();
        verify(unusedCompiler, never()).compile(any(), any());
    }

    @Test
    public void interruptedWaitRestoresThreadInterruptFlag() throws Exception {
        EmulationControllerTest.RunGate gate = new EmulationControllerTest.RunGate(CPU.RunState.STATE_RUNNING);
        AtomicBoolean interrupted = new AtomicBoolean(false);

        when(cpu.execute()).thenAnswer(inv -> gate.run());
        when(net.emustudio.application.TestCpu.context(cpu).getInstructionLocation()).thenReturn(0);

        Automation automation = automation(mockComputer(cpu), null, NO_GUI_SETTINGS, Automation.DONT_WAIT, null);

        Thread thread = new Thread(() -> {
            automation.run();
            interrupted.set(Thread.currentThread().isInterrupted());
        });
        try {
            thread.start();
            gate.awaitEntered();
            thread.interrupt();
            gate.awaitInterrupted();
            assertTrue(thread.isAlive());
            gate.release.countDown();
            thread.join(1000);

            assertFalse(thread.isAlive());
            assertTrue(interrupted.get());
            assertEquals(Automation.Reason.CANCELLED, automation.result().reason);
        } finally {
            gate.release.countDown();
            thread.join(1000);
        }
    }

    @Test
    public void cancellationDuringWindowSetupDoesNotStartCpu() throws Exception {
        Device device = mockIdleDevice();
        when(device.isGuiSupported()).thenReturn(true);
        CountDownLatch showingWindow = new CountDownLatch(1);
        CountDownLatch releaseWindow = new CountDownLatch(1);
        doAnswer(inv -> {
            assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
            showingWindow.countDown();
            assertTrue(releaseWindow.await(2, TimeUnit.SECONDS));
            return null;
        }).when(device).showGUI(null);
        Automation automation = automation(mockComputer(null, cpu, null, List.of(device)), null,
                new AppSettings(Config.inMemory(), false), Automation.DONT_WAIT, null);
        CompletableFuture<Void> run = CompletableFuture.runAsync(automation);

        try {
            assertTrue(showingWindow.await(2, TimeUnit.SECONDS));
            automation.cancel();
            assertFalse(run.isDone());
        } finally {
            releaseWindow.countDown();
            run.get(2, TimeUnit.SECONDS);
        }
        assertEquals(Automation.Reason.CANCELLED, automation.result().reason);
        verify(cpu, never()).execute();
    }

    @Test
    public void headlessRunAwaitsDeviceReadinessAndClosesAfterBothWorkersStop() throws Exception {
        Device device = mock(Device.class);
        CountDownLatch starting = new CountDownLatch(1);
        CountDownLatch stopping = new CountDownLatch(1);
        CompletableFuture<Void> ready = new CompletableFuture<>();
        CompletableFuture<Void> stopped = new CompletableFuture<>();
        when(device.startAutomation()).thenAnswer(inv -> {
            starting.countDown();
            return ready;
        });
        when(device.stopAutomation()).thenAnswer(inv -> {
            stopping.countDown();
            return stopped;
        });
        EmulationControllerTest.RunGate cpuWorker = new EmulationControllerTest.RunGate(CPU.RunState.STATE_RUNNING);
        when(cpu.execute()).thenAnswer(inv -> cpuWorker.run());
        Machine computer = mockComputer(null, cpu, null, List.of(device));
        RuntimeException stopFailure = new IllegalStateException("Device cleanup failed");
        RuntimeException cleanupFailure = new IllegalStateException("Could not close computer");
        when(computer.computer.closeAndReportFailures()).thenAnswer(inv -> {
            assertTrue(cpuWorker.exited.get());
            assertTrue(stopped.isDone());
            return List.of(cleanupFailure);
        });
        Automation automation = automation(computer, null, NO_GUI_SETTINGS, Automation.DONT_WAIT, null);
        CompletableFuture<Void> run = CompletableFuture.runAsync(automation);

        try {
            assertTrue(starting.await(2, TimeUnit.SECONDS));
            verify(cpu).reset();
            verify(cpu, never()).execute();
            verify(device, never()).showGUI(null);
            ready.complete(null);
            cpuWorker.awaitEntered();
            automation.cancel();
            cpuWorker.awaitInterrupted();
            assertTrue(stopping.await(2, TimeUnit.SECONDS));
            cpuWorker.release.countDown();
            assertFalse(run.isDone());
        } finally {
            ready.complete(null);
            cpuWorker.release.countDown();
            stopped.completeExceptionally(stopFailure);
            run.get(2, TimeUnit.SECONDS);
        }
        Automation.Result result = automation.result();
        assertEquals(Automation.Reason.CANCELLED, result.reason);
        assertEquals(List.of(stopFailure, cleanupFailure), result.failures);
        InOrder cpuLifecycle = inOrder(cpu);
        cpuLifecycle.verify(cpu).reset();
        cpuLifecycle.verify(cpu).startAutomation();
        cpuLifecycle.verify(cpu).execute();
        cpuLifecycle.verify(cpu).stopAutomation();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void runReportsProgressToListenerWhenAttached() throws Exception {
        when(net.emustudio.application.TestCpu.context(cpu).getInstructionLocation()).thenReturn(0x0010);
        BiConsumer<String, Boolean> progress = mock(BiConsumer.class);

        Automation automation = automation(mockComputer(cpu), null, NO_GUI_SETTINGS, 10, null);
        automation.setProgressListener(progress);

        automation.run();

        verify(progress).accept("Resetting CPU...", false);
        verify(progress).accept("Running emulation...", true);
        verify(progress).accept("Emulation completed", false);
        verifyNoMoreInteractions(progress);
    }

    @Test
    public void runReturnsWhenCpuStopsBeforeWaitBegins() throws Exception {
        stubCompilation(CompilerMessage.Type.INFO, "Compiled");
        stubCpuExecutionImmediately(CPU.RunState.STATE_STOPPED_NORMAL);
        when(net.emustudio.application.TestCpu.context(cpu).getInstructionLocation()).thenReturn(0x0042);

        automation(mockComputer(compiler, cpu), input, NO_GUI_SETTINGS, Automation.DONT_WAIT, null).run();

        verify(cpu).execute();
        verify(dialogs, never()).showError(anyString(), anyString());
    }

    @Test
    public void headlessRunIgnoresSavedBreakpoints() throws Exception {
        assertEquals(Automation.Reason.NORMAL_STOP, runAtSavedBreakpoint(NO_GUI_SETTINGS));
    }

    @Test
    public void interactiveRunHonorsSavedBreakpoints() throws Exception {
        AppSettings settings = new AppSettings(Config.inMemory(), false);
        assertEquals(Automation.Reason.BREAKPOINT, runAtSavedBreakpoint(settings));
    }

    private Automation.Reason runAtSavedBreakpoint(AppSettings settings) throws Exception {
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[1][16], 0);
        Config config = Config.inMemory();
        DebuggerConfig debuggerConfig = new DebuggerConfig(config);
        debuggerConfig.setBreakpoints(List.of(0));
        Machine computer = mockComputer(machine.cpu);
        EmulationController execution = computer.emulation;
        try (DebuggerSession debugger = new DebuggerSession(machine.cpu, "Test CPU", execution.cpuContext(), machine.memory, config, new MemoryAnnotations())) {
            execution.attachDebugger(debugger);
            doAnswer(call -> debugger.beforeStep()
                    ? CPU.RunState.STATE_STOPPED_BREAK : CPU.RunState.STATE_STOPPED_NORMAL).when(machine.cpu).execute();

            Automation automation = automation(computer, null, settings, Automation.DONT_WAIT, null);
            automation.run();

            assertTrue(automation.result().isSuccessful());
            assertEquals(List.of(0), debuggerConfig.getBreakpoints());
            return automation.result().reason;
        }
    }

    private void stubCompilation(CompilerMessage.Type messageType, String message) throws Exception {
        AtomicReference<CompilerListener> listener = new AtomicReference<>();
        doAnswer(inv -> { listener.set(inv.getArgument(0)); return null; })
                .when(compiler).addCompilerListener(any());
        doAnswer(inv -> {
            listener.get().onStart();
            SourceCodePosition position = SourceCodePosition.of(1, 1, input.toString());
            listener.get().onMessage(new CompilerMessage(messageType, message, position));
            listener.get().onFinish();
            if (messageType == CompilerMessage.Type.ERROR) throw new CompileException(position, message);
            return null;
        }).when(compiler).compile(eq(input), eq(Optional.empty()));
    }

    private void stubCpuExecution(CPU.RunState stopState) throws Exception {
        when(cpu.execute()).thenReturn(stopState);
    }

    private void stubCpuExecutionImmediately(CPU.RunState stopState) throws Exception {
        when(cpu.execute()).thenReturn(stopState);
    }

    private Device mockIdleDevice() {
        Device device = mock(Device.class);
        stubIdleAutomation(device);
        return device;
    }

    private void stubIdleAutomation(Plugin plugin) {
        when(plugin.startAutomation()).thenCallRealMethod();
        when(plugin.stopAutomation()).thenCallRealMethod();
    }

    private static final class Machine {
        final VirtualComputer computer;
        final EmulationController emulation;
        final CompilerSession compilation;

        Machine(VirtualComputer computer, EmulationController emulation, CompilerSession compilation) {
            this.computer = computer;
            this.emulation = emulation;
            this.compilation = compilation;
        }
    }

    private Automation automation(Machine machine, Path input, AppSettings settings, int wait, Integer location)
            throws AutomationException {
        return new Automation(machine.computer, machine.emulation, machine.compilation, input, settings, dialogs,
                wait, location);
    }

    private Machine mockComputer(Compiler compiler, CPU cpu, Memory memory, java.util.List<Device> devices) {
        VirtualComputer c = TestCompilation.computerWithCompiler(compiler);
        ComputerConfig config = mock(ComputerConfig.class);
        when(config.getName()).thenReturn("Test computer");
        when(c.getComputerConfig()).thenReturn(config);
        var target = new ProgramLoadTarget<>("memory", program, new CompiledProgramListener<ByteCode>() {
            @Override public boolean canLoadProgram(CompiledProgram<ByteCode> program) { return true; }
            @Override public void loadProgram(CompiledProgram<ByteCode> program) { writeMemory.run(); }
        }, true);
        var publication = new PublishedProgram(program, List.of(target));
        CompilerSession compilation = TestCompilation.compilationWithCompiler(compiler);
        doAnswer(call -> TestCompilation.compile(call).thenApply(ignored -> Optional.of(publication)))
                .when(compilation).compileAsync(any(), any(), any());
        when(c.getCPU()).thenReturn(Optional.ofNullable(cpu));
        when(c.getMemory()).thenReturn(Optional.ofNullable(memory));
        when(c.getDevices()).thenReturn(devices);
        for (Plugin plugin : Arrays.asList(compiler, memory, cpu)) {
            if (plugin != null) stubIdleAutomation(plugin);
        }
        EmulationController execution = new EmulationController(cpu,
                cpu == null ? null : net.emustudio.application.TestCpu.context(cpu), memory, devices, compiler);
        executions.add(execution);
        return new Machine(c, execution, compilation);
    }

    private Machine mockComputer(Compiler compiler, CPU cpu) {
        return mockComputer(compiler, cpu, null, Collections.emptyList());
    }

    private Machine mockComputer(CPU cpu) {
        return mockComputer(null, cpu, null, Collections.emptyList());
    }

    private Machine mockComputer() {
        return mockComputer(null, null, null, Collections.emptyList());
    }
}
