/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.api;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.plugin.cpu.CPU;

import java.util.concurrent.CompletableFuture;

/** Host-scheduled commands for a device that provides the operator's controls. */
public interface MachineControl {
    interface Provider extends ApplicationApi {
        /** Available after the virtual computer has initialized its plugins. */
        MachineControl getMachineControl();
    }

    CPU.RunState getRunState();

    boolean isBusy();

    boolean isTimedRunning();

    CompletableFuture<CPU.RunState> start();

    CompletableFuture<CPU.RunState> pause();

    CompletableFuture<CPU.RunState> step();

    /** Stops execution and resets only the CPU. */
    CompletableFuture<CPU.RunState> resetCpuOnly(int location);

    /** Resets the I/O devices while execution is paused. */
    CompletableFuture<Void> clearDevices();

    /** Runs a device operation on the machine worker while execution is paused. */
    CompletableFuture<Void> mutate(Runnable mutation);
}
