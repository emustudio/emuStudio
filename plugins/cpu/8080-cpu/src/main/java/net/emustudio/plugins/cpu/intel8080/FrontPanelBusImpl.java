/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

@ThreadSafe
final class FrontPanelBusImpl implements FrontPanelBus {
    private final CpuImpl cpu;

    FrontPanelBusImpl(CpuImpl cpu) {
        this.cpu = Objects.requireNonNull(cpu);
    }

    @Override
    public void setCaptured(boolean captured) {
        cpu.getPanelBus().setCaptured(captured);
    }

    @Override
    public Sample sample() {
        return cpu.getPanelBus().sample();
    }

    @Override
    public void examine(int address) {
        cpu.changeWhileStopped(() -> cpu.getPanelBus().examine(address));
    }

    @Override
    public void examineNext() {
        cpu.changeWhileStopped(() -> cpu.getPanelBus().examine(cpu.getEngine().PC + 1));
    }

    @Override
    public void deposit(byte data) {
        cpu.changeWhileStopped(() -> cpu.getPanelBus().deposit(cpu.getEngine().PC, data));
    }

    @Override
    public void depositNext(byte data) {
        cpu.changeWhileStopped(() -> cpu.getPanelBus().deposit(cpu.getEngine().PC + 1, data));
    }

    @Override
    public void setWriteProtected(boolean writeProtected) {
        cpu.changeWhileStopped(() -> cpu.getPanelBus().setWriteProtected(writeProtected));
    }
}
