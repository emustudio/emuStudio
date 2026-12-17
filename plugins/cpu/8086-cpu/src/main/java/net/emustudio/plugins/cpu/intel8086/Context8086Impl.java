/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.FrequencyCalculator;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;

import java.util.concurrent.atomic.AtomicInteger;

final class Context8086Impl extends AbstractCPUContext implements Context8086 {
    final FrequencyCalculator frequencyCalculator = new FrequencyCalculator();
    private final AtomicInteger interruptVector = new AtomicInteger(-1);
    private volatile EmulatorEngine engine;
    private volatile int frequencyKhz;

    void setEngine(EmulatorEngine engine) {
        this.engine = engine;
    }

    void setCPUFrequency(int frequencyKhz) {
        this.frequencyKhz = frequencyKhz;
    }

    /**
     * Takes the pending maskable interrupt vector.
     *
     * @return the vector, or -1 if no interrupt is pending
     */
    int takeInterruptVector() {
        return interruptVector.getAndSet(-1);
    }

    void clearInterrupt() {
        interruptVector.set(-1);
    }

    @Override
    public String getName() {
        return "Intel 8086/8088 CPU";
    }

    @Override
    public void signalNonMaskableInterrupt() {
        engine.requestNonMaskableInterrupt();
    }

    @Override
    public int getInstructionLocation() {
        EmulatorEngine engine = this.engine;
        return engine == null ? -1 : engine.address();
    }

    @Override
    public int getCPUFrequency() {
        return frequencyKhz;
    }

    @Override
    public float getCpuFrequencyKhz() {
        return frequencyCalculator.sample();
    }

    @Override
    public boolean isPassedCyclesSupported() {
        return true;
    }

    @Override
    public boolean isInterruptSupported() {
        return true;
    }

    @Override
    public void signalInterrupt(byte[] data) {
        if (data.length == 1) interruptVector.set(data[0] & 0xff);
    }
}
