/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.cpu.CPU;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

public class ApplicationApiImpl implements ApplicationApi {
    private final ContextPool contextPool;
    private final Dialogs dialogs;
    private final GUI gui;
    private final MemoryAnnotations annotations = new MemoryAnnotations();
    private final AtomicInteger programLocation = new AtomicInteger();
    // Plugins keep this control from construction, before any machine exists.
    private final MachineControl machineControl = new MachineControl() {
        @Override
        public CPU.RunState getRunState() {
            return machine.getRunState();
        }

        @Override
        public boolean isBusy() {
            return machine.isBusy();
        }

        @Override
        public boolean isTimedRunning() {
            return machine.isTimedRunning();
        }

        @Override
        public CompletableFuture<CPU.RunState> start() {
            return machine.start();
        }

        @Override
        public CompletableFuture<CPU.RunState> pause() {
            return machine.pause();
        }

        @Override
        public CompletableFuture<CPU.RunState> step() {
            return machine.step();
        }

        @Override
        public CompletableFuture<CPU.RunState> resetCpu(int location) {
            return machine.resetCpu(location);
        }

        @Override
        public CompletableFuture<Void> resetDevices() {
            return machine.resetDevices();
        }

        @Override
        public CompletableFuture<Void> runWhilePaused(Runnable operation) {
            return machine.runWhilePaused(operation);
        }
    };
    private volatile MachineControl machine = MachineControl.UNAVAILABLE;

    public ApplicationApiImpl(ContextPool contextPool, Dialogs dialogs, GUI gui) {
        this.contextPool = Objects.requireNonNull(contextPool);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.gui = gui;
    }

    @Override
    public MachineControl getMachineControl() {
        return machineControl;
    }

    /**
     * Directs plugin machine commands to the given machine, or {@link MachineControl#UNAVAILABLE}.
     */
    public void setMachineControl(MachineControl machine) {
        this.machine = Objects.requireNonNull(machine);
    }

    @Override
    public MemoryAnnotations getAnnotations() {
        return annotations;
    }

    @Override
    public ContextPool getContextPool() {
        return contextPool;
    }

    @Override
    public Dialogs getDialogs() {
        return dialogs;
    }

    @Override
    public GUI getGUI() {
        return gui;
    }

    @Override
    public int getProgramLocation() {
        return programLocation.get();
    }

    @Override
    public void setProgramLocation(int location) {
        programLocation.set(location);
    }
}
