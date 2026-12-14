/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;

import java.io.Closeable;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Two host-owned threads: commands publish lifecycle state; the worker executes machine operations.
 */
public final class EmulationController implements Closeable, MachineControl {
    private final ScheduledThreadPoolExecutor commands = new ScheduledThreadPoolExecutor(1, task -> new Thread(task, "machine-commands"));
    private volatile Thread workerThread;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> new Thread(() -> {
        workerThread = Thread.currentThread();
        task.run();
    }, "machine-cpu"));
    private final CPU cpu;
    private final CPUContext cpuContext;
    private final Memory memory;
    private final List<Device> devices;
    private volatile DebuggerSession debugger;
    private final Compiler compiler;
    private final List<Consumer<CPU.RunState>> executionListeners = new CopyOnWriteArrayList<>();
    private volatile CPU.RunState state = CPU.RunState.STATE_STOPPED_BREAK;
    private volatile boolean timedRunning, closing, stepping;
    private volatile CompletableFuture<CPU.RunState> runCompletion = CompletableFuture.completedFuture(state);
    private final CompletableFuture<Void> closed = new CompletableFuture<>();
    private volatile Task active;
    private volatile Pending pending;
    // Remaining fields belong exclusively to the command thread.
    private final Deque<Runnable> queuedLoads = new ArrayDeque<>();
    private ScheduledFuture<?> tick;
    private long timerGeneration;

    private enum Operation {
        CONTINUOUS, SINGLE_STEP, MUTATION, LOAD_RESET;

        boolean isMutation() {
            return this == MUTATION || this == LOAD_RESET;
        }
    }

    private static final class CpuExecutionFailure extends CompletionException {
        private final CPU.RunState state;

        CpuExecutionFailure(Throwable cause, CPU.RunState state) {
            super(cause);
            this.state = state;
        }
    }

    private static final class Task {
        final Operation operation;
        final CompletableFuture<CPU.RunState> result;
        private Thread runner;
        private boolean interrupted;

        Task(Operation operation, CompletableFuture<CPU.RunState> result) {
            this.operation = operation;
            this.result = result;
        }

        synchronized void requestStop() {
            if (operation.isMutation()) return;
            interrupted = true;
            if (runner != null) runner.interrupt();
        }

        synchronized void enter() {
            runner = Thread.currentThread();
            if (interrupted) runner.interrupt();
        }

        synchronized void exit() {
            runner = null;
        }
    }

    public enum LoadOutcome { LOADED, SOURCE_STEPPING_UNAVAILABLE }

    private static final class Pending {
        final CPU.RunState targetState;
        final Operation operation;
        final Runnable reset;
        final boolean executing;
        final CompletableFuture<CPU.RunState> result;

        Pending(CPU.RunState targetState, Operation operation, Runnable reset, CompletableFuture<CPU.RunState> result,
                boolean executing) {
            this.targetState = targetState;
            this.operation = operation;
            this.reset = reset;
            this.result = result;
            this.executing = executing;
        }
    }

    public EmulationController(CPU cpu, CPUContext cpuContext, Memory memory, List<Device> devices) {
        this(cpu, cpuContext, memory, devices, null);
    }

    public EmulationController(CPU cpu, CPUContext cpuContext, Memory memory, List<Device> devices, Compiler compiler) {
        this.cpu = cpu;
        this.cpuContext = cpu == null ? null : Objects.requireNonNull(cpuContext);
        this.memory = memory;
        this.devices = List.copyOf(devices);
        this.compiler = compiler;

        commands.setRemoveOnCancelPolicy(true);
        commands.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        commands.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
    }

    /** Attaches the virtual computer's debugger once while execution is paused. */
    public void attachDebugger(DebuggerSession session) {
        Objects.requireNonNull(session);
        this.<Void>command(result -> {
            requirePaused();
            if (debugger != null) throw new IllegalStateException("Debugger already attached");
            if (session.cpu != cpu || session.cpuContext != cpuContext)
                throw new IllegalArgumentException("Debugger belongs to another machine");
            debugger = session;
            result.complete(null);
        }).join();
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

    public boolean isWorkerThread() {
        return Thread.currentThread() == workerThread;
    }

    public int getInstructionLocation() {
        return cpuContext == null ? -1 : cpuContext.getInstructionLocation();
    }

    /**
     * Whether a step, machine edit, lifecycle command, or cooperative close is pending or executing.
     */
    public boolean isBusy() {
        Task task = active;
        return closing || pending != null || (task != null && task.operation != Operation.CONTINUOUS);
    }

    /**
     * Whether application-scheduled stepping is active, including the delay between instructions.
     */
    public boolean isTimedRunning() {
        return timedRunning;
    }

    /**
     * An individual instruction is executing; views can retain their paused controls.
     */
    public boolean isStepping() {
        return stepping;
    }

    public CPUContext cpuContext() {
        return cpuContext;
    }

    public CompletableFuture<CPU.RunState> runCompletion() {
        return runCompletion.copy();
    }

    private <T> CompletableFuture<T> command(Consumer<CompletableFuture<T>> operation) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            commands.execute(() -> {
                try {
                    if (closing) throw new IllegalStateException("Machine is closing");
                    operation.accept(result);
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            });
        } catch (RejectedExecutionException failure) {
            result.completeExceptionally(failure);
        }
        return result.copy();
    }

    private void requirePaused() {
        if (isBusy()) throw new IllegalStateException("Machine command is pending");
        if (active != null || state == CPU.RunState.STATE_RUNNING) throw new IllegalStateException("Pause CPU first");
    }

    public CompletableFuture<CPU.RunState> start() {
        return command(result -> {
            requireCpu();
            requirePaused();
            if (state != CPU.RunState.STATE_STOPPED_BREAK) throw new IllegalStateException("Reset CPU first");
            cancelTimer();
            runCompletion = new CompletableFuture<>();
            launch(Operation.CONTINUOUS, runCompletion, cpu::execute);
            result.complete(CPU.RunState.STATE_RUNNING);
        });
    }

    public CompletableFuture<CPU.RunState> step() {
        return command(result -> {
            requirePaused();
            cancelTimer();
            launchStep(result, -1, 0);
        });
    }

    public CompletableFuture<CPU.RunState> step(long delay, TimeUnit unit) {
        long nanos = Math.max(1, unit.toNanos(delay));
        return command(result -> {
            requireTimedStepAvailable();
            cancelTimer();
            timedRunning = true;
            long generation = timerGeneration;
            if (active == null) scheduleStep(generation, nanos, 0);
            else active.result.whenComplete((ignored, failure) -> {
                if (isTimerCurrent(generation)) scheduleStep(generation, nanos, nanos);
            });
            publish(state);
            result.complete(state);
        });
    }

    private void requireTimedStepAvailable() {
        requireCpu();
        if (pending != null || (isBusy() && !timedRunning)) throw new IllegalStateException("Machine command is pending");
        if (active != null && active.operation == Operation.CONTINUOUS)
            throw new IllegalStateException("Pause CPU first");
        if (state != CPU.RunState.STATE_STOPPED_BREAK && !timedRunning)
            throw new IllegalStateException("Reset CPU first");
    }

    private boolean isTimerCurrent(long generation) {
        return generation == timerGeneration && timedRunning && !closing;
    }

    private void scheduleStep(long generation, long delay, long initialDelay) {
        tick = commands.schedule(() -> {
            if (!isTimerCurrent(generation)) return;
            if (state != CPU.RunState.STATE_STOPPED_BREAK || active != null) {
                cancelTimer();
                return;
            }
            launchStep(new CompletableFuture<>(), generation, delay);
        }, initialDelay, TimeUnit.NANOSECONDS);
    }

    private void launchStep(CompletableFuture<CPU.RunState> result, long generation, long delay) {
        requireCpu();
        if (state != CPU.RunState.STATE_STOPPED_BREAK) throw new IllegalStateException("Reset CPU first");
        launch(Operation.SINGLE_STEP, result, cpu::step);
        if (generation >= 0) result.whenComplete((value, failure) -> {
            if (isTimerCurrent(generation)) {
                if (failure == null && value == CPU.RunState.STATE_STOPPED_BREAK)
                    scheduleStep(generation, delay, delay);
                else cancelTimer();
            }
        });
    }

    private void cancelTimer() {
        boolean changed = timedRunning;
        timerGeneration++;
        timedRunning = false;
        if (tick != null) tick.cancel(false);
        tick = null;
        if (changed) publish(state);
    }

    private void requireCpu() {
        if (cpu == null) throw new IllegalStateException("No CPU configured");
    }

    public CompletableFuture<CPU.RunState> pause() {
        return stop(CPU.RunState.STATE_STOPPED_BREAK, null);
    }

    public CompletableFuture<CPU.RunState> stop() {
        return stop(CPU.RunState.STATE_STOPPED_NORMAL, null);
    }

    /** Stops the active run without changing an already published stop state. */
    CompletableFuture<CPU.RunState> stopAutomationRun() {
        return command(result -> {
            if (active == null || active.operation != Operation.CONTINUOUS) {
                result.complete(state);
            } else {
                requestStop(CPU.RunState.STATE_STOPPED_NORMAL, null, result);
            }
        });
    }

    public CompletableFuture<CPU.RunState> reset() {
        return resetMachineAt(null);
    }

    public CompletableFuture<CPU.RunState> reset(int location) {
        return resetMachineAt(location);
    }

    private CompletableFuture<CPU.RunState> resetMachineAt(Integer location) {
        return stop(CPU.RunState.STATE_STOPPED_BREAK, () -> resetMachine(location));
    }

    @Override
    public CompletableFuture<CPU.RunState> resetCpu(int location) {
        return prepareCpu(location);
    }

    public CompletableFuture<CPU.RunState> prepareCpu(Integer location) {
        return stop(CPU.RunState.STATE_STOPPED_BREAK, () -> resetCpuOnWorker(location));
    }

    @Override
    public CompletableFuture<Void> resetDevices() {
        return runWhilePaused(this::resetDevicesOnWorker);
    }

    private CompletableFuture<CPU.RunState> stop(CPU.RunState targetState, Runnable reset) {
        return command(result -> requestStop(targetState, reset, result));
    }

    private void requestStop(CPU.RunState targetState, Runnable reset, CompletableFuture<CPU.RunState> result) {
        if (pending != null || (active != null && active.operation.isMutation()))
            throw new IllegalStateException("Machine command is pending");
        stopAndRun(targetState, Operation.MUTATION, reset, result);
    }

    private void stopAndRun(CPU.RunState targetState, Operation operation, Runnable reset,
                            CompletableFuture<CPU.RunState> result) {
        cancelTimer();
        pending = new Pending(targetState, operation, reset, result, active != null);
        publish(state);
        if (active != null) active.requestStop();
        else finishPending();
    }

    private void finishPending() {
        Pending operation = pending;
        if (operation == null) {
            finishClose();
            return;
        }
        if (operation.reset != null) {
            launch(operation.operation, operation.result, () -> {
                operation.reset.run();
                return operation.targetState;
            });
        } else {
            CPU.RunState nextState = state;
            if (!operation.executing && state == CPU.RunState.STATE_STOPPED_BREAK)
                nextState = operation.targetState;
            pending = null;
            publish(nextState);
            operation.result.complete(state);
            drainLoads();
            finishClose();
        }
    }

    private void resetMachine(Integer location) {
        if (compiler != null) compiler.reset();
        if (memory != null) memory.reset();
        resetDevicesOnWorker();
        resetCpuOnWorker(location);
    }

    private void resetDevicesOnWorker() {
        devices.forEach(Device::reset);
    }

    public CompletableFuture<Void> runWhilePaused(Runnable operation) {
        Objects.requireNonNull(operation);
        return this.<CPU.RunState>command(result -> {
            requirePaused();
            CPU.RunState previous = state;
            launch(Operation.MUTATION, result, () -> {
                operation.run();
                return previous;
            });
        }).thenApply(ignored -> null);
    }

    public CompletableFuture<LoadOutcome> loadProgram(CompiledProgram<?> program, Runnable load, Integer startOverride) {
        Objects.requireNonNull(program);
        Objects.requireNonNull(load);
        return command(result -> {
            queuedLoads.add(() -> loadAndReset(program, load, startOverride, result));
            drainLoads();
        });
    }

    private void drainLoads() {
        if (pending == null && (active == null || !active.operation.isMutation()) && !queuedLoads.isEmpty()) {
            queuedLoads.removeFirst().run();
        }
    }

    private void loadAndReset(CompiledProgram<?> program, Runnable load, Integer startOverride,
                              CompletableFuture<LoadOutcome> result) {
        int start = startOverride == null ? program.getEntryPoint().orElse(0) : startOverride;
        CompletableFuture<CPU.RunState> reset = new CompletableFuture<>();
        LoadOutcome[] outcome = {LoadOutcome.LOADED};
        reset.whenComplete((state, failure) -> {
            if (failure == null) result.complete(outcome[0]);
            else result.completeExceptionally(failure);
        });
        stopAndRun(CPU.RunState.STATE_STOPPED_BREAK, Operation.LOAD_RESET, () -> {
            load.run();
            if (debugger == null) {
                resetCpuOnWorker(start);
            } else {
                debugger.runMutation(() -> resetCpuOnWorker(start));
                if (!debugger.installCompiledProgram(compiler, program)) {
                    outcome[0] = LoadOutcome.SOURCE_STEPPING_UNAVAILABLE;
                }
            }
        }, reset);
    }

    private void resetCpuOnWorker(Integer location) {
        if (cpu == null) return;
        if (location == null) cpu.reset();
        else cpu.reset(location);
        if (debugger != null) debugger.cpuReset();
    }

    private void launch(Operation kind, CompletableFuture<CPU.RunState> result, Callable<CPU.RunState> operation) {
        CPU.RunState previousState = state;
        Task task = new Task(kind, result);
        active = task;
        stepping = kind == Operation.SINGLE_STEP;
        publish(kind.isMutation() ? state : CPU.RunState.STATE_RUNNING);
        worker.execute(() -> executeTask(task, operation, previousState));
    }

    private void executeTask(Task task, Callable<CPU.RunState> operation, CPU.RunState previousState) {
        task.enter();
        CPU.RunState returned;
        Throwable failure = null;
        try {
            returned = invokeOperation(task, operation);
        } catch (Throwable problem) {
            failure = problem instanceof CompletionException && problem.getCause() != null ? problem.getCause() : problem;
            if (task.operation.isMutation()) returned = previousState;
            else if (problem instanceof CpuExecutionFailure) returned = ((CpuExecutionFailure) problem).state;
            else returned = AbstractCPU.classifyExecutionFailure(failure);
        } finally {
            task.exit();
            Thread.interrupted();
        }
        CPU.RunState value = returned;
        Throwable error = failure;
        commands.execute(() -> finished(task, value, error));
    }

    private CPU.RunState invokeOperation(Task task, Callable<CPU.RunState> operation) {
        CPU.RunState[] returned = {CPU.RunState.STATE_STOPPED_BAD_INSTR};
        Runnable action = () -> {
            try {
                returned[0] = Objects.requireNonNull(operation.call());
            } catch (Exception | Error problem) {
                if (!task.operation.isMutation() && cpu instanceof AbstractCPU) {
                    // The CPU publishes its stop reason before rethrowing the original failure.
                    CPU.RunState reason = cpuContext.getRunState();
                    if (reason == CPU.RunState.STATE_STOPPED_ADDR_FALLOUT || reason == CPU.RunState.STATE_STOPPED_BAD_INSTR) {
                        throw new CpuExecutionFailure(problem, reason);
                    }
                }
                if (problem instanceof Error) throw (Error) problem;
                throw new CompletionException(problem);
            }
        };
        if (debugger == null || task.operation == Operation.LOAD_RESET) action.run();
        else if (task.operation.isMutation()) debugger.runMutation(action);
        else if (task.operation == Operation.SINGLE_STEP) debugger.runStep(action);
        else debugger.runExecution(action);
        return returned[0];
    }

    private void finished(Task task, CPU.RunState returned, Throwable failure) {
        if (active != task) return;
        if (returned == CPU.RunState.STATE_RUNNING)
            returned = closing ? CPU.RunState.STATE_STOPPED_NORMAL
                    : pending != null ? pending.targetState : CPU.RunState.STATE_STOPPED_BREAK;
        active = null;
        stepping = false;
        if (pending != null && task.result == pending.result) {
            pending = null;
        }
        publish(returned, true);
        if (failure == null) task.result.complete(state);
        else task.result.completeExceptionally(failure);
        if (pending != null) finishPending();
        else {
            drainLoads();
            finishClose();
        }
    }

    private void publish(CPU.RunState value) {
        publish(value, false);
    }

    private void publish(CPU.RunState value, boolean internalStateChanged) {
        CPU.RunState previous = state;
        state = value;
        if (!internalStateChanged && previous == value) return;
        if (debugger != null) debugger.executionChanged(previous, value);
        executionListeners.forEach(listener -> listener.accept(value));
    }

    public CompletableFuture<Void> closeAsync() {
        try {
            commands.execute(() -> {
                if (closing) return;
                closing = true;
                cancelTimer();
                publish(state);
                if (active != null) active.requestStop();
                else if (pending == null) finishClose();
            });
        } catch (RejectedExecutionException failure) {
            if (!closed.isDone()) closed.completeExceptionally(failure);
        }
        return closed.copy();
    }

    private void finishClose() {
        if (!closing || active != null || pending != null || worker.isShutdown()) return;
        worker.shutdown();
        commands.shutdown();
        closed.complete(null);
    }

    /**
     * Blocking lifecycle hook for non-UI callers. UI callers use closeAsync().
     */
    @Override
    public void close() {
        closeAsync().join();
    }
}
