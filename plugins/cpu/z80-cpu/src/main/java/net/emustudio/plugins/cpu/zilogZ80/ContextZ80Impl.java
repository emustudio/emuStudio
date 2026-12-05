/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.emulib.plugin.cpu.FrequencyCalculator;
import net.emustudio.plugins.cpu.intel8080.AbstractCpuPortContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import javax.annotation.concurrent.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ThreadSafe
public final class ContextZ80Impl extends AbstractCpuPortContext implements ContextZ80 {

    final FrequencyCalculator frequencyCalculator = new FrequencyCalculator();

    @Override
    public int getInstructionLocation() {
        return engine == null ? -1 : engine.PC;
    }

    @Override
    public float getCpuFrequencyKhz() {
        return frequencyCalculator.sample();
    }

    public final static int DEFAULT_FREQUENCY_KHZ = 4000;
    private final static Logger LOGGER = LoggerFactory.getLogger(ContextZ80Impl.class);

    private volatile EmulatorEngine engine;
    private volatile int clockFrequencyKHz = DEFAULT_FREQUENCY_KHZ;

    public ContextZ80Impl() {
        super("Z80", LOGGER);
    }

    public void setEngine(EmulatorEngine engine) {
        this.engine = engine;
    }

    @Override
    public void detachDevice(int port) {
        if (removeDevice(port)) {
            LOGGER.debug("Detached device from port {}", port);
        }
    }

    @Override
    public boolean isInterruptSupported() {
        return true;
    }

    @Override
    public void signalInterrupt(byte[] data) {
        engine.requestMaskableInterrupt(data);
    }

    @Override
    public int getCPUFrequency() {
        return clockFrequencyKHz;
    }

    @Override
    public void setCPUFrequency(int frequency) {
        if (frequency <= 0) {
            throw new IllegalArgumentException("Invalid CPU frequency (expected > 0): " + frequency);
        }
        clockFrequencyKHz = frequency;
    }

    @Override
    public void signalNonMaskableInterrupt() {
        engine.requestNonMaskableInterrupt();
    }

    @Override
    public void addCycles(long tStates) {
        engine.addExecutedCyclesPerTimeSlice(tStates);
    }

    @Override
    public void setInterruptDuration(int tStates) {
        engine.setInterruptDuration(tStates);
    }

    @Override
    public void clearInterrupt() {
        engine.clearMaskableInterrupt();
    }

    @Override
    public boolean isPassedCyclesSupported() {
        return true;
    }
}
