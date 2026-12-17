/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.TestCompilation;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.compilation.ProgramLoadTarget;
import net.emustudio.application.compilation.PublishedProgram;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.DebuggerTestMachine;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.InOrder;

import javax.swing.SwingUtilities;
import java.lang.reflect.Executable;
import java.nio.file.Path;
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
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.mockCpu;
import static net.emustudio.emulib.plugin.cpu.CPU.RunState.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** One automation run: compile and load the input, run the CPU until it stops, then close the machine. */
public class AutomationTest {
    private static final AppSettings HEADLESS = new AppSettings(Config.inMemory(), true);
    private static final AppSettings INTERACTIVE = new AppSettings(Config.inMemory(), false);
    private static final String ERROR_DIALOG = "Error during automation. Please consult log file for details.";

    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private final Compiler compiler = mock(Compiler.class);
    private final CPU cpu = mockCpu();
    private final Dialogs dialogs = mock(Dialogs.class);
    private final Runnable writeMemory = mock(Runnable.class);
    private final CompiledProgram<ByteCode> programWithoutEntryPoint = new CompiledProgram<>(
            new ByteCode(0x10, new byte[] {0x76}), OptionalInt.empty(), List.of(), Map.of(), List.of());
    private Path input;

    @Before
    public void setUp() throws Exception {
        input = temporary.newFile("program.asm").toPath();
        when(cpu.execute()).thenReturn(STATE_STOPPED_NORMAL);
    }

    @Test(expected = AutomationException.class)
    public void missingInputFileIsRejected() throws Exception {
        automation(machine(null, null, null, List.of()), input.resolveSibling("missing.asm"), HEADLESS, 10, null);
    }

    @Test
    public void compileErrorFailsTheRunWithoutStartingTheCpu() throws Exception {
        compilerReports(CompilerMessage.Type.ERROR);
        Automation automation = automation(machine(compiler, cpu, null, List.of()), input, HEADLESS, 50, null);

        automation.run();

        assertFailedWith("Compilation failed. Automation cannot continue.", automation.result());
        verify(cpu, never()).execute();
        verify(dialogs).showError(ERROR_DIALOG, "Emulation automation");
    }

    @Test
    public void compiledProgramIsLoadedThenTheCpuRunsFromTheStartOverride() throws Exception {
        compilerReports(CompilerMessage.Type.INFO);
        Device device = idle(mock(Device.class));
        Automation automation = automation(machine(compiler, cpu, mock(Memory.class), List.of(device)),
                input, HEADLESS, Automation.DONT_WAIT, 0x20);

        automation.run();

        assertEquals(Automation.Reason.NORMAL_STOP, automation.result().reason);
        assertTrue(automation.result().isSuccessful());
        InOrder order = inOrder(writeMemory, cpu);
        order.verify(writeMemory).run();
        order.verify(cpu).reset(0x20);
        order.verify(cpu).execute();
        verify(device, never()).showGUI(any());
        verifyNoInteractions(dialogs);
    }

    @Test
    public void buildWithWarningsAndNoEntryPointStartsAtZero() throws Exception {
        compilerReports(CompilerMessage.Type.WARNING);
        Automation automation = automation(machine(compiler, cpu, null, List.of()), input, HEADLESS, 200, null);

        automation.run();

        assertTrue(automation.result().isSuccessful());
        verify(cpu).reset(0);
        verify(cpu).execute();
    }

    @Test
    public void buildThatNoMemoryCanLoadFailsTheRun() throws Exception {
        compilerReports(CompilerMessage.Type.INFO);
        Machine machine = machine(compiler, cpu, null, List.of());
        publishes(machine.compilation, new PublishedProgram(programWithoutEntryPoint, List.of()));
        Automation automation = automation(machine, input, HEADLESS, 200, null);

        automation.run();

        assertFailedWith("Memory does not support this compiled program", automation.result());
        verify(cpu, never()).execute();
    }

    @Test
    public void runWithoutInputResetsAndRunsTheCpuWithoutCompiling() throws Exception {
        List<String> progress = new ArrayList<>();
        Automation automation = automation(machine(compiler, cpu, null, List.of()), null, HEADLESS, 20, null);
        automation.setProgressListener((message, stopEnabled) -> progress.add(message + (stopEnabled ? " [stop]" : "")));

        automation.run();

        verify(cpu).reset();
        verify(cpu).execute();
        verify(compiler, never()).compile(any(), any());
        assertEquals(List.of("Resetting CPU...", "Running emulation... [stop]", "Emulation completed"), progress);
    }

    @Test(timeout = 5000)
    public void interruptingTheRunCancelsItAndKeepsTheInterruptFlag() throws Exception {
        CpuGate gate = new CpuGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.hold());
        Automation automation = automation(machine(null, cpu, null, List.of()), null, HEADLESS, Automation.DONT_WAIT, null);
        AtomicBoolean interruptFlag = new AtomicBoolean();
        Thread runner = new Thread(() -> {
            automation.run();
            interruptFlag.set(Thread.currentThread().isInterrupted());
        });

        try (gate) {
            runner.start();
            gate.awaitEntered();
            runner.interrupt();
            gate.awaitInterrupted();
            assertTrue("The run waits for the CPU to exit", runner.isAlive());
        }
        runner.join(2000);

        assertFalse(runner.isAlive());
        assertTrue(interruptFlag.get());
        assertEquals(Automation.Reason.CANCELLED, automation.result().reason);
    }

    @Test(timeout = 5000)
    public void cancellingWhileDeviceWindowsOpenPreventsCpuStart() throws Exception {
        Device device = idle(mock(Device.class));
        when(device.isGuiSupported()).thenReturn(true);
        CountDownLatch showing = new CountDownLatch(1);
        CountDownLatch cancelled = new CountDownLatch(1);
        doAnswer(call -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            showing.countDown();
            assertTrue(cancelled.await(2, TimeUnit.SECONDS));
            return null;
        }).when(device).showGUI(null);
        Automation automation = automation(machine(null, cpu, null, List.of(device)), null, INTERACTIVE,
                Automation.DONT_WAIT, null);
        CompletableFuture<Void> run = CompletableFuture.runAsync(automation);

        assertTrue(showing.await(2, TimeUnit.SECONDS));
        automation.cancel();
        assertFalse(run.isDone());
        cancelled.countDown();
        run.get(2, TimeUnit.SECONDS);

        assertEquals(Automation.Reason.CANCELLED, automation.result().reason);
        verify(cpu, never()).execute();
    }

    @Test(timeout = 5000)
    public void headlessRunWaitsForDeviceReadinessAndClosesOnlyAfterCpuAndDeviceStop() throws Exception {
        CompletableFuture<Void> deviceReady = new CompletableFuture<>();
        CompletableFuture<Void> deviceStopped = new CompletableFuture<>();
        CountDownLatch starting = new CountDownLatch(1);
        CountDownLatch stopping = new CountDownLatch(1);
        Device device = mock(Device.class);
        when(device.startAutomation()).thenAnswer(call -> { starting.countDown(); return deviceReady; });
        when(device.stopAutomation()).thenAnswer(call -> { stopping.countDown(); return deviceStopped; });
        CpuGate gate = new CpuGate(STATE_RUNNING);
        when(cpu.execute()).thenAnswer(call -> gate.hold());
        Machine machine = machine(null, cpu, null, List.of(device));
        RuntimeException stopFailure = new IllegalStateException("Device cleanup failed");
        RuntimeException closeFailure = new IllegalStateException("Could not close computer");
        when(machine.computer.closeAndReportFailures()).thenAnswer(call -> {
            assertTrue(gate.hasExited());
            assertTrue(deviceStopped.isDone());
            return List.of(closeFailure);
        });
        Automation automation = automation(machine, null, HEADLESS, Automation.DONT_WAIT, null);
        CompletableFuture<Void> run = CompletableFuture.runAsync(automation);

        try (gate) {
            assertTrue(starting.await(2, TimeUnit.SECONDS));
            verify(cpu).reset();
            verify(cpu, never()).execute();
            deviceReady.complete(null);
            gate.awaitEntered();
            automation.cancel();
            gate.awaitInterrupted();
            assertTrue(stopping.await(2, TimeUnit.SECONDS));
            gate.release();
            assertFalse("The run waits for the device to stop", run.isDone());
            deviceStopped.completeExceptionally(stopFailure);
            run.get(2, TimeUnit.SECONDS);
        } finally {
            deviceReady.complete(null);
            deviceStopped.complete(null);
        }

        assertEquals(Automation.Reason.CANCELLED, automation.result().reason);
        assertEquals(List.of(stopFailure, closeFailure), automation.result().failures);
        InOrder cpuLifecycle = inOrder(cpu);
        cpuLifecycle.verify(cpu).reset();
        cpuLifecycle.verify(cpu).startAutomation();
        cpuLifecycle.verify(cpu).execute();
        cpuLifecycle.verify(cpu).stopAutomation();
    }

    @Test
    public void headlessRunIgnoresSavedBreakpoints() throws Exception {
        assertEquals(Automation.Reason.NORMAL_STOP, runAtSavedBreakpoint(HEADLESS));
    }

    @Test
    public void interactiveRunHonorsSavedBreakpoints() throws Exception {
        assertEquals(Automation.Reason.BREAKPOINT, runAtSavedBreakpoint(INTERACTIVE));
    }

    @Test
    public void automationApiUsesNoDesktopGuiTypes() {
        Stream<Class<?>> fieldTypes = Arrays.stream(Automation.class.getDeclaredFields()).map(field -> field.getType());
        Stream<Class<?>> parameterTypes = Stream.concat(
                        Arrays.stream(Automation.class.getDeclaredConstructors()),
                        Arrays.stream(Automation.class.getDeclaredMethods()))
                .flatMap((Executable executable) -> Arrays.stream(executable.getParameterTypes()));

        assertTrue(Stream.concat(fieldTypes, parameterTypes).noneMatch(type ->
                type.getPackage() != null && type.getPackage().getName().startsWith("net.emustudio.application.gui")));
    }

    private Automation.Reason runAtSavedBreakpoint(AppSettings settings) throws Exception {
        DebuggerTestMachine debuggerMachine = new DebuggerTestMachine(new byte[1][16], 0);
        Config config = Config.inMemory();
        DebuggerConfig debuggerConfig = new DebuggerConfig(config);
        debuggerConfig.setBreakpoints(List.of(0));
        Machine machine = machine(null, debuggerMachine.cpu, null, List.of());
        try (DebuggerSession debugger = new DebuggerSession(debuggerMachine.cpu, "Test CPU",
                machine.emulation.cpuContext(), debuggerMachine.memory, config, new MemoryAnnotations())) {
            machine.emulation.attachDebugger(debugger);
            doAnswer(call -> debugger.beforeStep() ? STATE_STOPPED_BREAK : STATE_STOPPED_NORMAL)
                    .when(debuggerMachine.cpu).execute();
            Automation automation = automation(machine, null, settings, Automation.DONT_WAIT, null);

            automation.run();

            assertTrue(automation.result().isSuccessful());
            assertEquals("The run must not change saved breakpoints", List.of(0), debuggerConfig.getBreakpoints());
            return automation.result().reason;
        }
    }

    private static void assertFailedWith(String message, Automation.Result result) {
        assertEquals(Automation.Reason.FAILED, result.reason);
        assertEquals(List.of(message), result.failures.stream().map(Throwable::getMessage).collect(Collectors.toList()));
    }

    /** The compiler reports one message of the given type; an error fails the build. */
    private void compilerReports(CompilerMessage.Type type) throws Exception {
        List<CompilerListener> listeners = new ArrayList<>();
        doAnswer(call -> listeners.add(call.getArgument(0))).when(compiler).addCompilerListener(any());
        doAnswer(call -> {
            SourceCodePosition position = SourceCodePosition.of(1, 1, input.toString());
            for (CompilerListener listener : listeners) {
                listener.onStart();
                listener.onMessage(new CompilerMessage(type, type + " message", position));
                listener.onFinish();
            }
            if (type == CompilerMessage.Type.ERROR) throw new CompileException(position, "Broken source");
            return null;
        }).when(compiler).compile(input, Optional.empty());
    }

    private static <T extends Plugin> T idle(T plugin) {
        when(plugin.startAutomation()).thenCallRealMethod();
        when(plugin.stopAutomation()).thenCallRealMethod();
        return plugin;
    }

    private static void publishes(CompilerSession compilation, PublishedProgram publication) {
        doAnswer(call -> TestCompilation.compile(call).thenApply(ignored -> Optional.of(publication)))
                .when(compilation).compileAsync(any(), any(), any());
    }

    private Automation automation(Machine machine, Path input, AppSettings settings, int wait, Integer start)
            throws AutomationException {
        return new Automation(machine.computer, machine.emulation, machine.compilation, input, settings, dialogs,
                wait, start);
    }

    /** A virtual computer whose compilation publishes {@link #programWithoutEntryPoint} for its memory. */
    private Machine machine(Compiler compiler, CPU cpu, Memory memory, List<Device> devices) {
        VirtualComputer computer = TestCompilation.computerWithCompiler(compiler);
        ComputerConfig config = mock(ComputerConfig.class);
        when(config.getName()).thenReturn("Test computer");
        when(computer.getComputerConfig()).thenReturn(config);
        when(computer.getCPU()).thenReturn(Optional.ofNullable(cpu));
        when(computer.getMemory()).thenReturn(Optional.ofNullable(memory));
        when(computer.getDevices()).thenReturn(devices);
        Stream.of(compiler, memory, cpu).filter(plugin -> plugin != null).forEach(AutomationTest::idle);

        CompilerSession compilation = TestCompilation.compilationWithCompiler(compiler);
        publishes(compilation, new PublishedProgram(programWithoutEntryPoint, List.of(new ProgramLoadTarget<>(
                "memory", programWithoutEntryPoint, new CompiledProgramListener<ByteCode>() {
                    @Override public boolean canLoadProgram(CompiledProgram<ByteCode> program) { return true; }
                    @Override public void loadProgram(CompiledProgram<ByteCode> program) { writeMemory.run(); }
                }, true))));
        EmulationController emulation = new EmulationController(
                cpu, cpu == null ? null : context(cpu), memory, devices, compiler);
        return new Machine(computer, emulation, compilation);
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
}
