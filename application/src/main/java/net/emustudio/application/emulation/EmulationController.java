/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.application.DaemonThreads;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static net.emustudio.emulib.plugin.cpu.CPU.RunState.*;

/**
 * Controls the computer with two threads:
 * <ul>
 *     <li>the command thread executes commands one by one, in the order they were given; it is free while the CPU runs, so
 *     it can end the run, or refuse a command,</li>
 *     <li>the emulation thread runs the CPU and resets plugins. Only the command thread gives it work.</li>
 * </ul>
 * {@link #pause()} and {@link #stop()} also ask a running CPU at once, so they reach it even if an earlier command still
 * waits.
 */
@ThreadSafe
public class EmulationController implements MachineControl, Closeable {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmulationController.class);
    private static final long REQUEST_REPEAT_MILLIS = 10;

    private final ExecutorService commands = Executors.newSingleThreadExecutor(DaemonThreads.named("emuStudio-commands"));
    private final ExecutorService emulation = Executors.newSingleThreadExecutor(DaemonThreads.named("emuStudio-emulation"));
    private final List<RunStateListener> listeners = new CopyOnWriteArrayList<>();

    private volatile Machine machine;

    private volatile CPU.RunState runState = STATE_STOPPED_BREAK;
    private volatile int programStart;
    private volatile boolean closed;
    // ends the timed run when it is counted down; null if there is no timed run
    private volatile CountDownLatch timedRunEnd;

    // counted down when the last run has ended; used only in the command thread
    private CountDownLatch runEnded;

    /**
     * Gives the controller the plugins of an initialized computer. Commands given before fail.
     *
     * @param cpu     CPU
     * @param memory  memory, or null
     * @param devices devices
     * @throws IllegalStateException if plugins were already given
     */
    public synchronized void attach(CPU cpu, Memory memory, List<Device> devices) {
        if (machine != null) {
            throw new IllegalStateException("The controller already controls a computer");
        }
        machine = new Machine(Objects.requireNonNull(cpu), memory, List.copyOf(devices));
    }

    @Override
    public CPU.RunState getRunState() {
        return runState;
    }

    @Override
    public void addRunStateListener(RunStateListener listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    @Override
    public void removeRunStateListener(RunStateListener listener) {
        listeners.remove(listener);
    }

    public boolean isTimedRunning() {
        return timedRunEnd != null;
    }

    @Override
    public void setProgramStart(int address) {
        programStart = address;
    }

    @Override
    public CompletableFuture<Void> start() {
        return command(() -> {
            requirePaused("start");
            startRun(machine.cpu::run);
        });
    }

    /**
     * Executes one instruction after another, with a delay between them. The computer is running all the time.
     *
     * @param delay delay between instructions
     * @param unit  unit of the delay
     * @return future which completes when the first instruction is about to be executed
     */
    public CompletableFuture<Void> startTimed(long delay, TimeUnit unit) {
        return command(() -> {
            requirePaused("start");
            CPU cpu = machine.cpu;
            CountDownLatch end = new CountDownLatch(1);
            timedRunEnd = end;
            startRun(() -> {
                CPU.RunState state;
                do {
                    state = cpu.step();
                } while (state == STATE_STOPPED_BREAK && !end.await(delay, unit));
                return state;
            });
        });
    }

    @Override
    public CompletableFuture<Void> pause() {
        askRunningCpu(CPU::pause);
        return command(() -> endRun(CPU::pause));
    }

    @Override
    public CompletableFuture<Void> step() {
        return command(() -> {
            requirePaused("step");
            try {
                setState(emulation.submit(machine.cpu::step).get());
            } catch (Exception e) {
                setState(STATE_STOPPED_NORMAL);
                throw e;
            }
        });
    }

    @Override
    public CompletableFuture<Void> stop() {
        askRunningCpu(CPU::stop);
        return command(() -> {
            endRun(CPU::stop);
            if (runState == STATE_STOPPED_BREAK) {
                machine.cpu.stop();
                setState(STATE_STOPPED_NORMAL);
            }
        });
    }

    @Override
    public CompletableFuture<Void> reset() {
        return command(() -> {
            endRun(CPU::stop);
            Machine m = machine;
            emulation.submit(() -> {
                if (m.memory != null) {
                    m.memory.reset();
                }
                m.cpu.reset(programStart);
                m.devices.forEach(Device::reset);
            }).get();
            setState(STATE_STOPPED_BREAK);
        });
    }

    @Override
    public CompletableFuture<Void> resetCpu(int address) {
        return command(() -> {
            endRun(CPU::stop);
            emulation.submit(() -> machine.cpu.reset(address)).get();
            setState(STATE_STOPPED_BREAK);
        });
    }

    /**
     * Sets the address of the next instruction. The computer must not be running.
     *
     * @param address address of the next instruction
     * @return future which completes after the change; it fails with {@link IllegalArgumentException} for an invalid address
     */
    public CompletableFuture<Void> setInstructionLocation(int address) {
        return command(() -> {
            if (runState == STATE_RUNNING) {
                throw new IllegalStateException("Cannot jump while the computer is running");
            }
            emulation.submit(() -> machine.cpu.setInstructionLocation(address)).get();
        });
    }

    /**
     * Changes the computer while the CPU does not run. A running CPU is paused and stays paused. Commands given later
     * wait until the change is done. If there is no CPU to control, the change is done at once in the calling thread.
     *
     * @param change the change; it must not wait for other commands
     * @return future which completes after the change; it fails with the exception of the change
     */
    public CompletableFuture<Void> changePaused(Callable<Void> change) {
        if (machine == null) {
            try {
                change.call();
                return CompletableFuture.completedFuture(null);
            } catch (Exception | LinkageError e) {
                return CompletableFuture.failedFuture(e);
            }
        }
        return command(() -> {
            endRun(CPU::pause);
            emulation.submit(change).get();
        });
    }

    @Override
    public CompletableFuture<Void> resetDevices() {
        return command(() -> {
            if (runState == STATE_RUNNING) {
                throw new IllegalStateException("Devices cannot be reset while the computer is running");
            }
            emulation.submit(() -> machine.devices.forEach(Device::reset)).get();
        });
    }

    /**
     * Stops the CPU and ends the threads. Commands which wait in the queue and further commands fail.
     */
    @Override
    public void close() {
        closed = true;
        askCpu(CPU::stop);
        shutDown(commands);
        // the command which was being executed could have started the CPU
        askCpu(CPU::stop);
        shutDown(emulation);
    }

    private static void shutDown(ExecutorService executor) {
        executor.shutdown();
        try {
            if (executor.awaitTermination(5, TimeUnit.SECONDS)) {
                return;
            }
            LOGGER.warn("The computer did not stop in time; interrupting its thread");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        executor.shutdownNow();
    }

    private void askRunningCpu(Consumer<CPU> request) {
        if (runState == STATE_RUNNING) {
            askCpu(request);
        }
    }

    private void askCpu(Consumer<CPU> request) {
        CountDownLatch end = timedRunEnd;
        if (end != null) {
            end.countDown();
        }
        Machine m = machine;
        if (m != null) {
            request.accept(m.cpu);
        }
    }

    private void startRun(Callable<CPU.RunState> run) {
        CountDownLatch ended = new CountDownLatch(1);
        runEnded = ended;
        setState(STATE_RUNNING);
        emulation.execute(() -> {
            try {
                emulate(run);
            } finally {
                ended.countDown();
            }
        });
    }

    private void emulate(Callable<CPU.RunState> run) {
        CPU.RunState state = STATE_STOPPED_NORMAL;
        try {
            state = run.call();
        } catch (Exception | LinkageError e) {
            LOGGER.error("CPU failed", e);
        } finally {
            timedRunEnd = null;
            setState(state);
        }
    }

    /**
     * Asks a running CPU to end the run until it ends. The request is repeated, because a CPU ignores it if it has not
     * begun to run yet.
     */
    private void endRun(Consumer<CPU> request) throws InterruptedException {
        if (runState == STATE_RUNNING) {
            do {
                askCpu(request);
            } while (!runEnded.await(REQUEST_REPEAT_MILLIS, TimeUnit.MILLISECONDS));
        }
    }

    private void requirePaused(String command) {
        if (runState != STATE_STOPPED_BREAK) {
            throw new IllegalStateException("Cannot " + command + " the computer in state " + runState);
        }
    }

    private void setState(CPU.RunState state) {
        runState = state;
        for (RunStateListener listener : listeners) {
            try {
                listener.runStateChanged(state);
            } catch (RuntimeException | LinkageError e) {
                LOGGER.error("Run state listener failed", e);
            }
        }
    }

    private CompletableFuture<Void> command(Command command) {
        if (machine == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("The computer is not initialized"));
        }
        CompletableFuture<Void> result = new CompletableFuture<>();
        try {
            commands.execute(() -> {
                try {
                    if (closed) {
                        throw new IllegalStateException("The computer is closed");
                    }
                    command.run();
                    result.complete(null);
                } catch (ExecutionException e) {
                    result.completeExceptionally(e.getCause());
                } catch (Throwable e) {
                    result.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) {
            result.completeExceptionally(new IllegalStateException("The computer is closed", e));
        }
        return result;
    }

    private static final class Machine {
        final CPU cpu;
        final Memory memory;
        final List<Device> devices;

        Machine(CPU cpu, Memory memory, List<Device> devices) {
            this.cpu = cpu;
            this.memory = memory;
            this.devices = devices;
        }
    }

    @FunctionalInterface
    private interface Command {
        void run() throws Exception;
    }
}
