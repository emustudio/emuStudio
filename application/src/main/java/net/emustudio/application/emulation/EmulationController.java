/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.emulation;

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
 * Controls the computer. Commands are executed one by one in a command thread, in the order they were given. The CPU runs
 * in the emulation thread, which also resets plugins. {@link #pause()} and {@link #stop()} also ask a running CPU at once,
 * so they reach it even if an earlier command still waits.
 */
@ThreadSafe
public class EmulationController implements MachineControl, Closeable {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmulationController.class);
    private static final long REQUEST_REPEAT_MILLIS = 10;

    private final ExecutorService commands = Executors.newSingleThreadExecutor(daemon("emuStudio-commands"));
    private final ExecutorService emulation = Executors.newSingleThreadExecutor(daemon("emuStudio-emulation"));
    private final List<RunStateListener> listeners = new CopyOnWriteArrayList<>();
    private final Semaphore wakeUp = new Semaphore(0);

    private volatile Machine machine;

    private volatile CPU.RunState runState = STATE_STOPPED_BREAK;
    private volatile int programStart;
    private volatile boolean timedRunning;
    private volatile boolean closed;

    // used only in the command thread
    private Future<?> running = CompletableFuture.completedFuture(null);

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
        return timedRunning;
    }

    /**
     * Sets the address where the CPU starts after {@link #reset()}. emuStudio sets it after a memory has loaded a program.
     *
     * @param address entry point of the program
     */
    public void setProgramStart(int address) {
        programStart = address;
    }

    @Override
    public CompletableFuture<Void> start() {
        return command(() -> {
            requirePaused("start");
            setState(STATE_RUNNING);
            runOnEmulationThread(machine.cpu::run);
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
            wakeUp.drainPermits();
            timedRunning = true;
            setState(STATE_RUNNING);
            CPU cpu = machine.cpu;
            runOnEmulationThread(() -> {
                CPU.RunState state = cpu.step();
                while (state == STATE_STOPPED_BREAK && timedRunning && !wakeUp.tryAcquire(delay, unit)) {
                    state = cpu.step();
                }
                return state;
            });
        });
    }

    @Override
    public CompletableFuture<Void> pause() {
        askRunningCpu(CPU::pause);
        return command(() -> {
            if (runState == STATE_RUNNING) {
                CPU cpu = machine.cpu;
                awaitRunning(() -> {
                    interruptTimedRunning();
                    cpu.pause();
                });
            }
        });
    }

    @Override
    public CompletableFuture<Void> step() {
        return command(() -> {
            requirePaused("step");
            try {
                setState(onEmulationThread(machine.cpu::step));
            } catch (Exception e) {
                setState(STATE_STOPPED_NORMAL);
                throw e;
            }
        });
    }

    @Override
    public CompletableFuture<Void> stop() {
        askRunningCpu(CPU::stop);
        return command(this::stopCpu);
    }

    @Override
    public CompletableFuture<Void> reset() {
        return command(() -> {
            haltRunningCpu();
            Machine m = machine;
            int start = programStart;
            onEmulationThread(() -> {
                if (m.memory != null) {
                    m.memory.reset();
                }
                m.cpu.reset(start);
                m.devices.forEach(Device::reset);
                return null;
            });
            setState(STATE_STOPPED_BREAK);
        });
    }

    @Override
    public CompletableFuture<Void> resetCpu(int address) {
        return command(() -> {
            haltRunningCpu();
            onEmulationThread(() -> {
                machine.cpu.reset(address);
                return null;
            });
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
            onEmulationThread(() -> {
                machine.cpu.setInstructionLocation(address);
                return null;
            });
        });
    }

    @Override
    public CompletableFuture<Void> resetDevices() {
        return command(() -> {
            if (runState == STATE_RUNNING) {
                throw new IllegalStateException("Devices cannot be reset while the computer is running");
            }
            onEmulationThread(() -> {
                machine.devices.forEach(Device::reset);
                return null;
            });
        });
    }

    /**
     * Stops the CPU and ends the threads. Commands which wait in the queue and further commands fail.
     */
    @Override
    public void close() {
        closed = true;
        haltCpu();
        commands.shutdown();
        try {
            if (!commands.awaitTermination(5, TimeUnit.SECONDS)) {
                commands.shutdownNow();
            }
            // the command which was being executed could have started the CPU
            haltCpu();
            emulation.shutdown();
            if (!emulation.awaitTermination(5, TimeUnit.SECONDS)) {
                LOGGER.warn("The CPU did not stop in time; interrupting the emulation thread");
                emulation.shutdownNow();
            }
        } catch (InterruptedException e) {
            commands.shutdownNow();
            haltCpu();
            emulation.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private void haltCpu() {
        interruptTimedRunning();
        Machine m = machine;
        if (m != null) {
            m.cpu.stop();
        }
    }

    private void askRunningCpu(Consumer<CPU> request) {
        Machine m = machine;
        if (m != null && !closed && runState == STATE_RUNNING) {
            interruptTimedRunning();
            request.accept(m.cpu);
        }
    }

    /**
     * Runs the CPU on the emulation thread, and waits until it is about to begin.
     */
    private void runOnEmulationThread(Callable<CPU.RunState> emulate) throws InterruptedException {
        CountDownLatch began = new CountDownLatch(1);
        running = emulation.submit(() -> {
            began.countDown();
            finished(emulate);
        });
        began.await();
    }

    private void finished(Callable<CPU.RunState> emulate) {
        CPU.RunState state = STATE_STOPPED_NORMAL;
        try {
            state = emulate.call();
        } catch (Exception | LinkageError e) {
            LOGGER.error("CPU failed", e);
        } finally {
            timedRunning = false;
            setState(state);
        }
    }

    private void stopCpu() throws Exception {
        haltRunningCpu();
        if (runState == STATE_STOPPED_BREAK) {
            machine.cpu.stop();
            setState(STATE_STOPPED_NORMAL);
        }
    }

    private void haltRunningCpu() throws InterruptedException {
        if (runState == STATE_RUNNING) {
            CPU cpu = machine.cpu;
            awaitRunning(() -> {
                interruptTimedRunning();
                cpu.stop();
            });
        }
    }

    private void interruptTimedRunning() {
        timedRunning = false;
        wakeUp.release();
    }

    /**
     * Asks the CPU to end the run until it ends. The request is repeated, because a CPU ignores it if it has not begun
     * to run yet.
     */
    private void awaitRunning(Runnable request) throws InterruptedException {
        while (true) {
            request.run();
            try {
                running.get(REQUEST_REPEAT_MILLIS, TimeUnit.MILLISECONDS);
                return;
            } catch (TimeoutException e) {
                // the CPU still runs
            } catch (ExecutionException e) {
                LOGGER.error("Emulation failed", e.getCause());
                return;
            }
        }
    }

    private void requirePaused(String command) {
        if (runState != STATE_STOPPED_BREAK) {
            throw new IllegalStateException("Cannot " + command + " the computer in state " + runState);
        }
    }

    private <T> T onEmulationThread(Callable<T> task) throws Exception {
        try {
            return emulation.submit(task).get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw e;
        }
    }

    private void setState(CPU.RunState state) {
        runState = state;
        for (RunStateListener listener : listeners) {
            try {
                listener.runStateChanged(state);
            } catch (RuntimeException e) {
                LOGGER.error("Run state listener failed", e);
            }
        }
    }

    private CompletableFuture<Void> command(Command command) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        if (closed) {
            result.completeExceptionally(new IllegalStateException("The computer is closed"));
            return result;
        }
        if (machine == null) {
            result.completeExceptionally(new IllegalStateException("The computer is not initialized"));
            return result;
        }
        try {
            commands.execute(() -> {
                try {
                    if (closed) {
                        throw new IllegalStateException("The computer is closed");
                    }
                    command.run();
                    result.complete(null);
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

    private static ThreadFactory daemon(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
