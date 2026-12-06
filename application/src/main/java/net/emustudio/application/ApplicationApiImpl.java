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

    public ApplicationApiImpl(ContextPool contextPool, Dialogs dialogs, GUI gui, VirtualComputer computer) {
        this.contextPool = Objects.requireNonNull(contextPool);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.gui = gui;
        this.computer = Objects.requireNonNull(computer);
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

    private MachineControl machineControl() {
        return computer.getActiveExecution().orElse(ApplicationApi.UNAVAILABLE);
    }

    @Override
    public CPU.RunState getRunState() {
        return machineControl().getRunState();
    }

    @Override
    public boolean isBusy() {
        return machineControl().isBusy();
    }

    @Override
    public boolean isTimedRunning() {
        return machineControl().isTimedRunning();
    }

    @Override
    public CompletableFuture<CPU.RunState> start() {
        return machineControl().start();
    }

    @Override
    public CompletableFuture<CPU.RunState> pause() {
        return machineControl().pause();
    }

    @Override
    public CompletableFuture<CPU.RunState> step() {
        return machineControl().step();
    }

    @Override
    public CompletableFuture<CPU.RunState> resetCpuOnly(int location) {
        return machineControl().resetCpuOnly(location);
    }

    @Override
    public CompletableFuture<Void> clearDevices() {
        return machineControl().clearDevices();
    }

    @Override
    public CompletableFuture<Void> mutate(Runnable mutation) {
        return machineControl().mutate(mutation);
    }
}
