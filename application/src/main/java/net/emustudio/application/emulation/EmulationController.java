/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.compilation.ProgramLoadTarget;
import net.emustudio.application.compilation.PublishedProgram;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.Closeable;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Runs CPU execution, machine edits and lifecycle commands in order on one host thread, "machine-cpu".
 * Callers check commands under this object's lock; pause, stop, reset, load and close interrupt the CPU directly.
 */
public final class EmulationController implements Closeable, MachineControl {
    private final ScheduledThreadPoolExecutor machine = new ScheduledThreadPoolExecutor(1, task -> new Thread(task, "machine-cpu"));
    private final CPU cpu;
    private final CPUContext cpuContext;
    private final Memory memory;
    private final List<Device> devices;
    private final Compiler compiler;
    private final MemoryContext<?> inspectionMemory;
    private final ApplicationApiImpl api;
    private final List<Consumer<CPU.RunState>> executionListeners = new CopyOnWriteArrayList<>();
    private volatile DebuggerSession debugger;
    private volatile CPU.RunState state = CPU.RunState.STATE_STOPPED_BREAK;
    private volatile CompletableFuture<CPU.RunState> runCompletion = CompletableFuture.completedFuture(state);
    // The remaining fields change only under this object's lock.
    private volatile boolean closing, timedRunning;
    private volatile boolean running;           // continuous execution is queued or executing
    private volatile boolean stepping;          // one instruction is queued or executing
    private volatile int queuedCommands;        // stops, resets, loads and edits that have not finished
    private Thread cpuThread;                   // the thread inside cpu.execute() or cpu.step()
    private CPU.RunState stopTarget;            // where an interrupted CPU stops
    private ScheduledFuture<?> tick;
    private long timerGeneration, timerDelay;

    public EmulationController(CPU cpu, CPUContext cpuContext, Memory memory, List<Device> devices) {
        this(cpu, cpuContext, memory, devices, null);
    }

    public EmulationController(CPU cpu, CPUContext cpuContext, Memory memory, List<Device> devices, Compiler compiler) {
        this(cpu, cpuContext, memory, devices, compiler, null, null);
    }

    private EmulationController(CPU cpu, CPUContext cpuContext, Memory memory, List<Device> devices, Compiler compiler,
                                MemoryContext<?> inspectionMemory, ApplicationApiImpl api) {
        this.cpu = cpu;
        this.cpuContext = cpu == null ? null : Objects.requireNonNull(cpuContext);
        this.memory = memory;
        this.devices = List.copyOf(devices);
        this.compiler = compiler;
        this.inspectionMemory = inspectionMemory;
        this.api = api;
        machine.setRemoveOnCancelPolicy(true);
    }

    /**
     * Creates the machine of an initialized virtual computer, with a debugger when it has a CPU,
     * and directs plugin machine commands to it until it closes.
     */
    public static EmulationController create(VirtualComputer computer, ContextPoolImpl contexts, ApplicationApiImpl api)
            throws ContextNotFoundException {
        CPU cpu = computer.getCPU().orElse(null);
        Memory memory = computer.getMemory().orElse(null);
        String cpuTitle = cpu == null ? null : computer.getPluginDescriptor(cpu).map(PluginDescriptor::title).orElse("CPU");
        CPUContext cpuContext = null;
        MemoryContext<?> inspectionMemory = null;
        if (cpu != null) {
            long cpuId = computer.pluginId(cpu);
            cpuContext = contexts.findOwned(cpuId, CPUContext.class).orElseThrow(() ->
                    new ContextNotFoundException("Configured CPU " + cpuTitle + " has no CPUContext"));
            inspectionMemory = cpuMemory(contexts, cpuId);
        }
        if (inspectionMemory == null && memory != null) {
            inspectionMemory = contexts.findOwned(computer.pluginId(memory), MemoryContext.class).orElse(null);
        }
        EmulationController controller = new EmulationController(cpu, cpuContext, memory, computer.getDevices(),
                computer.getCompiler().orElse(null), inspectionMemory, api);
        if (cpu != null) {
            try {
                controller.attachDebugger(new DebuggerSession(cpu, cpuTitle, cpuContext, inspectionMemory,
                        computer.getComputerConfig().getConfig(), api.getAnnotations()));
            } catch (RuntimeException | Error failure) {
                controller.close();
                throw failure;
            }
        }
        api.setMachineControl(controller);
        return controller;
    }

    private static MemoryContext<?> cpuMemory(ContextPoolImpl contexts, long cpuId) {
        try {
            // Follows the CPU's configured memory connection, including any intervening bus.
            return contexts.get(cpuId, MemoryContext.class);
        } catch (ContextNotFoundException noConnection) {
            return null;
        }
    }

    /**
     * Attaches the virtual computer's debugger once while execution is paused.
     */
    public synchronized void attachDebugger(DebuggerSession session) {
        Objects.requireNonNull(session);
        requirePaused();
        if (debugger != null) throw new IllegalStateException("Debugger already attached");
        if (session.cpu != cpu || session.cpuContext != cpuContext)
            throw new IllegalArgumentException("Debugger belongs to another machine");
        debugger = session;
    }

    public CPU.RunState getRunState() {
        return state;
    }

    public void addExecutionListener(Consumer<CPU.RunState> listener) {
        executionListeners.add(Objects.requireNonNull(listener));
    }

    public void removeExecutionListener(Consumer<CPU.RunState> listener) {
        executionListeners.remove(listener);
    }

    public int getInstructionLocation() {
        return cpuContext == null ? -1 : cpuContext.getInstructionLocation();
    }

    public CPUContext cpuContext() {
        return cpuContext;
    }

    public Optional<DebuggerSession> getDebugger() {
        return Optional.ofNullable(debugger);
    }

    /**
     * The memory the CPU sees, or the configured memory when the CPU has no memory connection.
     */
    public Optional<MemoryContext<?>> getInspectionMemory() {
        return Optional.ofNullable(inspectionMemory);
    }

    /**
     * Whether a step, machine edit, lifecycle command, or cooperative close is pending or executing.
     */
    public boolean isBusy() {
        return closing || queuedCommands > 0 || stepping;
    }

    /**
     * Whether application-scheduled stepping is active, including the delay between instructions.
     */
    public boolean isTimedRunning() {
        return timedRunning;
    }

    /**
     * An individual instruction is queued or executing; views can retain their paused controls.
     */
    public boolean isStepping() {
        return stepping;
    }

    public CompletableFuture<CPU.RunState> runCompletion() {
        return runCompletion.copy();
    }

    public synchronized CompletableFuture<CPU.RunState> start() {
        try {
            requireCpuAtBreak();
            cancelTimer();
            running = true;
            CompletableFuture<CPU.RunState> started = new CompletableFuture<>();
            CompletableFuture<CPU.RunState> completion = new CompletableFuture<>();
            runCompletion = completion;
            machine.execute(() -> runCpu(false, started, completion));
            return started;
        } catch (IllegalStateException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    public synchronized CompletableFuture<CPU.RunState> step() {
        try {
            requireCpuAtBreak();
            cancelTimer();
            stepping = true;
            CompletableFuture<CPU.RunState> result = new CompletableFuture<>();
            machine.execute(() -> runCpu(true, null, result));
            return result;
        } catch (IllegalStateException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    public synchronized CompletableFuture<CPU.RunState> step(long delay, TimeUnit unit) {
        long nanos = Math.max(1, unit.toNanos(delay));
        try {
            requireOpen();
            requireCpu();
            if (isBusy() && !timedRunning) throw new IllegalStateException("Machine command is pending");
            if (running) throw new IllegalStateException("Pause CPU first");
            if (state != CPU.RunState.STATE_STOPPED_BREAK && !timedRunning)
                throw new IllegalStateException("Reset CPU first");
            cancelTimer();
            timedRunning = true;
            timerDelay = nanos;
            // An executing instruction schedules the next tick when it finishes.
            if (!stepping) scheduleTick(0);
            return CompletableFuture.completedFuture(state);
        } catch (IllegalStateException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    public CompletableFuture<CPU.RunState> pause() {
        return stop(CPU.RunState.STATE_STOPPED_BREAK, null);
    }

    public CompletableFuture<CPU.RunState> stop() {
        return stop(CPU.RunState.STATE_STOPPED_NORMAL, null);
    }

    /**
     * Stops the active run without changing an already published stop state.
     */
    synchronized CompletableFuture<CPU.RunState> stopAutomationRun() {
        if (!running && !closing) return CompletableFuture.completedFuture(state);
        return stop(CPU.RunState.STATE_STOPPED_NORMAL, null);
    }

    public CompletableFuture<CPU.RunState> reset() {
        return stop(CPU.RunState.STATE_STOPPED_BREAK, () -> resetMachine(null));
    }

    public CompletableFuture<CPU.RunState> reset(int location) {
        return stop(CPU.RunState.STATE_STOPPED_BREAK, () -> resetMachine(location));
    }

    @Override
    public CompletableFuture<CPU.RunState> resetCpu(int location) {
        return prepareCpu(location);
    }

    public CompletableFuture<CPU.RunState> prepareCpu(Integer location) {
        return stop(CPU.RunState.STATE_STOPPED_BREAK, () -> resetCpuAt(location));
    }

    @Override
    public CompletableFuture<Void> resetDevices() {
        return runWhilePaused(() -> devices.forEach(Device::reset));
    }

    public synchronized CompletableFuture<Void> runWhilePaused(Runnable operation) {
        Objects.requireNonNull(operation);
        try {
            requirePaused();
            return queueCommand(true, () -> {
                operation.run();
                return state;
            }).thenApply(ignored -> null);
        } catch (IllegalStateException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    public synchronized CompletableFuture<Void> loadProgram(CompiledProgram<?> program, Runnable load, Integer startOverride) {
        Objects.requireNonNull(program);
        Objects.requireNonNull(load);
        try {
            requireOpen();
            interruptCpu(CPU.RunState.STATE_STOPPED_BREAK);
            int start = startOverride == null ? program.getEntryPoint().orElse(0) : startOverride;
            return queueCommand(true, () -> {
                load.run();
                resetCpuAt(start);
                if (debugger != null) debugger.installCompiledProgram(compiler, program);
                return CPU.RunState.STATE_STOPPED_BREAK;
            }).thenApply(ignored -> null);
        } catch (IllegalStateException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    /**
     * Loads the publication into its execution target and resets the CPU to the program start.
     */
    public CompletableFuture<Void> loadProgram(PublishedProgram publication, Integer startOverride) {
        return publication.getExecutionTarget()
                .map(target -> loadProgram(target, startOverride))
                .orElseGet(() -> CompletableFuture.failedFuture(
                        new IllegalStateException("Memory does not support this compiled program")));
    }

    /**
     * Loads one compiler output. A memory load also resets the CPU; other targets load beside the machine.
     */
    public CompletableFuture<Void> loadProgram(ProgramLoadTarget<?> target, Integer startOverride) {
        if (!target.enabled) {
            return CompletableFuture.failedFuture(new IllegalStateException("Load target is unavailable"));
        }
        if (!target.loadsMemory) {
            return CompletableFuture.runAsync(target::load);
        }
        CompiledProgram<?> program = target.program;
        return loadProgram(program, target::load, startOverride).thenRun(() -> {
            if (api != null) api.setProgramLocation(program.getEntryPoint().orElse(0));
        });
    }

    /**
     * Interrupts the CPU and completes after all queued machine work finishes.
     */
    public synchronized CompletableFuture<Void> closeAsync() {
        if (!closing) {
            closing = true;
            cancelTimer();
            if (cpuThread != null) cpuThread.interrupt();
        }
        CompletableFuture<Void> closed = new CompletableFuture<>();
        try {
            machine.execute(() -> {
                machine.shutdown();
                closed.complete(null);
            });
        } catch (RejectedExecutionException alreadyClosed) {
            closed.complete(null);
        }
        return closed;
    }

    /**
     * Stops the machine, then detaches it from plugins and closes the debugger.
     * UI callers first call closeAsync() so they can dispose views before this blocks.
     */
    @Override
    public void close() {
        closeAsync().join();
        if (api != null) api.setMachineControl(MachineControl.UNAVAILABLE);
        DebuggerSession session = debugger;
        if (session != null) session.close();
    }

    private void requireOpen() {
        if (closing) throw new IllegalStateException("Machine is closing");
    }

    private void requireCpu() {
        if (cpu == null) throw new IllegalStateException("No CPU configured");
    }

    private void requirePaused() {
        requireOpen();
        if (isBusy()) throw new IllegalStateException("Machine command is pending");
        if (running || state == CPU.RunState.STATE_RUNNING) throw new IllegalStateException("Pause CPU first");
    }

    private void requireCpuAtBreak() {
        requirePaused();
        requireCpu();
        if (state != CPU.RunState.STATE_STOPPED_BREAK) throw new IllegalStateException("Reset CPU first");
    }

    /**
     * Interrupts the CPU and, after it exits, runs the optional reset.
     */
    private synchronized CompletableFuture<CPU.RunState> stop(CPU.RunState target, Runnable reset) {
        try {
            requireOpen();
            if (queuedCommands > 0) throw new IllegalStateException("Machine command is pending");
            boolean executing = interruptCpu(target);
            if (reset != null) return queueCommand(true, () -> {
                reset.run();
                return target;
            });
            // An executing CPU publishes its own stop state; an idle one changes only from a break.
            return queueCommand(false, () ->
                    !executing && state == CPU.RunState.STATE_STOPPED_BREAK ? target : state);
        } catch (IllegalStateException rejected) {
            return CompletableFuture.failedFuture(rejected);
        }
    }

    /**
     * Cancels timed stepping and interrupts queued or executing CPU work; returns whether there was any.
     */
    private boolean interruptCpu(CPU.RunState target) {
        cancelTimer();
        if (stopTarget == null) stopTarget = target;
        if (cpuThread != null) cpuThread.interrupt();
        return running || stepping;
    }

    /**
     * Queues a stop, reset, load or edit after earlier machine work; the command returns the next state.
     * The debugger sees a machine edit as one edit, and listeners are always notified after it.
     */
    private CompletableFuture<CPU.RunState> queueCommand(boolean edit, Callable<CPU.RunState> command) {
        queuedCommands++;
        CompletableFuture<CPU.RunState> result = new CompletableFuture<>();
        machine.execute(() -> {
            CPU.RunState next = state;
            Throwable failure = null;
            DebuggerSession session = debugger;
            try {
                next = edit && session != null ? session.editMachine(command) : command.call();
            } catch (Throwable problem) {
                failure = problem;
            }
            CPU.RunState previous;
            synchronized (this) {
                queuedCommands--;
                stopTarget = null;
                previous = state;
                state = next;
            }
            if (edit || previous != next) publish(previous, next);
            if (failure == null) result.complete(next);
            else result.completeExceptionally(failure);
        });
        return result;
    }

    private void resetMachine(Integer location) {
        if (compiler != null) compiler.reset();
        if (memory != null) memory.reset();
        devices.forEach(Device::reset);
        resetCpuAt(location);
    }

    private void resetCpuAt(Integer location) {
        if (cpu == null) return;
        if (location == null) cpu.reset();
        else cpu.reset(location);
        if (debugger != null) debugger.flow.reset();
    }

    /**
     * Runs one instruction or continuous execution, then publishes where the CPU stopped.
     */
    private void runCpu(boolean singleStep, CompletableFuture<CPU.RunState> started, CompletableFuture<CPU.RunState> result) {
        CPU.RunState previous = state;
        state = CPU.RunState.STATE_RUNNING;
        publish(previous, CPU.RunState.STATE_RUNNING);
        if (started != null) started.complete(CPU.RunState.STATE_RUNNING);
        synchronized (this) {
            cpuThread = Thread.currentThread();
            // Keeps a stop that arrived before the CPU started.
            if (closing || stopTarget != null) cpuThread.interrupt();
        }
        CPU.RunState next;
        Throwable failure = null;
        try {
            next = executeCpu(singleStep);
        } catch (Throwable problem) {
            failure = problem;
            next = AbstractCPU.classifyExecutionFailure(problem);
        }
        synchronized (this) {
            cpuThread = null;
            Thread.interrupted();
            if (next == CPU.RunState.STATE_RUNNING) {
                if (closing) next = CPU.RunState.STATE_STOPPED_NORMAL;
                else if (stopTarget != null) next = stopTarget;
                else next = CPU.RunState.STATE_STOPPED_BREAK;
            }
            state = next;
            if (singleStep) stepping = false;
            else running = false;
            if (timedRunning) {
                if (failure == null && next == CPU.RunState.STATE_STOPPED_BREAK) scheduleTick(timerDelay);
                else cancelTimer();
            }
        }
        publish(CPU.RunState.STATE_RUNNING, next);
        if (failure == null) result.complete(next);
        else result.completeExceptionally(failure);
    }

    /**
     * Calls the CPU inside the debugger's step or execution scope.
     */
    private CPU.RunState executeCpu(boolean singleStep) throws Exception {
        DebuggerSession session = debugger;
        Callable<CPU.RunState> run = singleStep ? cpu::step : cpu::execute;
        return Objects.requireNonNull(session == null ? run.call() : session.execute(run, singleStep));
    }

    private void scheduleTick(long delay) {
        long generation = timerGeneration;
        tick = machine.schedule(() -> {
            synchronized (this) {
                // A tick that started before the timer changed does nothing.
                if (generation != timerGeneration) return;
                stepping = true;
            }
            runCpu(true, null, new CompletableFuture<>());
        }, delay, TimeUnit.NANOSECONDS);
    }

    private void cancelTimer() {
        timerGeneration++;
        timedRunning = false;
        if (tick != null) tick.cancel(false);
        tick = null;
    }

    /**
     * Notifies the debugger and host listeners.
     */
    private void publish(CPU.RunState previous, CPU.RunState next) {
        if (debugger != null) debugger.executionChanged(previous, next);
        executionListeners.forEach(listener -> listener.accept(next));
    }
}
