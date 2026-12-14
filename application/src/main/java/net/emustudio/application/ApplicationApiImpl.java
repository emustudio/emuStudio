/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application;

import net.emustudio.application.virtualcomputer.VirtualComputer;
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
    private final VirtualComputer computer;
    private final AtomicInteger programLocation = new AtomicInteger();

    private final MachineControl machineControl = new MachineControl() {
        @Override
        public CPU.RunState getRunState() {
            return computer.getMachineControl().getRunState();
        }

        @Override
        public boolean isBusy() {
            return computer.getMachineControl().isBusy();
        }

        @Override
        public boolean isTimedRunning() {
            return computer.getMachineControl().isTimedRunning();
        }

        @Override
        public CompletableFuture<CPU.RunState> start() {
            return computer.getMachineControl().start();
        }

        @Override
        public CompletableFuture<CPU.RunState> pause() {
            return computer.getMachineControl().pause();
        }

        @Override
        public CompletableFuture<CPU.RunState> step() {
            return computer.getMachineControl().step();
        }

        @Override
        public CompletableFuture<CPU.RunState> resetCpu(int location) {
            return computer.getMachineControl().resetCpu(location);
        }

        @Override
        public CompletableFuture<Void> resetDevices() {
            return computer.getMachineControl().resetDevices();
        }

        @Override
        public CompletableFuture<Void> runWhilePaused(Runnable operation) {
            return computer.getMachineControl().runWhilePaused(operation);
        }
    };

    public ApplicationApiImpl(ContextPool contextPool, Dialogs dialogs, GUI gui, VirtualComputer computer) {
        this.contextPool = Objects.requireNonNull(contextPool);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.gui = gui;
        this.computer = Objects.requireNonNull(computer);
    }

    @Override
    public MachineControl getMachineControl() {
        return machineControl;
    }

    @Override
    public MemoryAnnotations getAnnotations() {
        return computer.getAnnotations();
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
    public void setProgramLocation(int location) {
        programLocation.set(location);
    }

    @Override
    public int getProgramLocation() {
        return programLocation.get();
    }
}
