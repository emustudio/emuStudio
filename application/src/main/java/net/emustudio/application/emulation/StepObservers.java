/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Lets more observers watch instructions of one CPU, which accepts just one. Nobody else may set the observer of the CPU.
 * <p>
 * A CPU without an observer is much faster, so the CPU has one only if there is somebody to notify.
 */
@ThreadSafe
public final class StepObservers {
    private static final Logger LOGGER = LoggerFactory.getLogger(StepObservers.class);

    private final CPU cpu;
    @GuardedBy("this")
    private final List<StepObserver> observers = new ArrayList<>();

    public StepObservers(CPU cpu) {
        this.cpu = Objects.requireNonNull(cpu);
    }

    /**
     * @param observer notified from the next instruction. If it fails, it is removed.
     */
    public synchronized void add(StepObserver observer) {
        observers.add(Objects.requireNonNull(observer));
        cpu.setStepObserver(new Group(observers));
    }

    /**
     * @param observer it can still get the end of the instruction which is just executed
     */
    public synchronized void remove(StepObserver observer) {
        if (observers.remove(observer)) {
            cpu.setStepObserver(observers.isEmpty() ? null : new Group(observers));
        }
    }

    private final class Group implements StepObserver {
        private final List<StepObserver> members;

        Group(List<StepObserver> members) {
            this.members = List.copyOf(members);
        }

        @Override
        public void beforeStep(int address) {
            forEach(observer -> observer.beforeStep(address));
        }

        @Override
        public void read(int address, Object value) {
            forEach(observer -> observer.read(address, value));
        }

        @Override
        public void input(String source, int address, Object value) {
            forEach(observer -> observer.input(source, address, value));
        }

        @Override
        public void output(String source, int address, Object value) {
            forEach(observer -> observer.output(source, address, value));
        }

        @Override
        public void interrupt(String description) {
            forEach(observer -> observer.interrupt(description));
        }

        @Override
        public void afterStep(int nextAddress, long cycles, CPU.RunState state) {
            forEach(observer -> observer.afterStep(nextAddress, cycles, state));
        }

        private void forEach(Consumer<StepObserver> notification) {
            for (StepObserver observer : members) {
                try {
                    notification.accept(observer);
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.error("Observer of instructions failed; it is removed", e);
                    remove(observer);
                }
            }
        }
    }
}
