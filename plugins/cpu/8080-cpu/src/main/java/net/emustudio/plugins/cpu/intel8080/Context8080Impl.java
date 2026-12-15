/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.plugin.cpu.FrequencyCalculator;
import javax.annotation.concurrent.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ThreadSafe
public class Context8080Impl extends AbstractCpuPortContext {

    final FrequencyCalculator frequencyCalculator = new FrequencyCalculator();

    @Override
    public int getInstructionLocation() {
        return cpu == null ? -1 : cpu.PC;
    }

    @Override
    public float getCpuFrequencyKhz() {
        return frequencyCalculator.sample();
    }

    public final static int DEFAULT_FREQUENCY_KHZ = 2000;
    private final static Logger LOGGER = LoggerFactory.getLogger(Context8080Impl.class);
    private volatile EmulatorEngine cpu;
    private volatile int clockFrequency;

    public Context8080Impl() {
        this(DEFAULT_FREQUENCY_KHZ);
    }

    Context8080Impl(int frequency) {
        super("8080", LOGGER);
        setCPUFrequency(frequency);
    }

    @Override
    public final void setCPUFrequency(int frequency) {
        if (frequency <= 0) {
            throw new IllegalArgumentException("Invalid CPU frequency (expected > 0): " + frequency);
        }
        clockFrequency = frequency;
    }

    public void setCpu(EmulatorEngine cpu) {
        this.cpu = cpu;
    }

    @Override
    public boolean isFrontPanelSupported() {
        return true;
    }

    @Override
    public Sample sample() {
        return cpu.sampleBus();
    }

    @Override
    public void setBusCaptureEnabled(boolean enabled) {
        cpu.setBusCaptureEnabled(enabled);
    }

    @Override
    public void examine(int address) {
        cpu.examine(address);
        fireStateChanged(getRunState(), cpu.PC, getCpuFrequencyKhz());
    }

    @Override
    public void deposit(int address, int data) {
        cpu.deposit(address, data);
        fireStateChanged(getRunState(), cpu.PC, getCpuFrequencyKhz());
    }

    @Override
    public void setWriteProtected(boolean protectedMemory) {
        cpu.setWriteProtected(protectedMemory);
    }

    @Override
    public void detachDevice(int port) {
        if (removeDevice(port)) {
            LOGGER.debug("[port={}] Device was detached from CPU", port);
        }
    }

    @Override
    public void detachAllDevices() {
        LOGGER.info("Detaching all devices from CPU");
        super.detachAllDevices();
    }

    @Override
    public boolean isInterruptSupported() {
        return true;
    }

    @Override
    public boolean isPassedCyclesSupported() {
        return true;
    }

    /**
     * Signals raw interrupt to the CPU.
     * <p>
     * The interrupting device can insert any instruction on the data bus for
     * execution by the CPU. The first byte of a multibyte instruction is read
     * during the interrupt acknowledge cycle. Subsequent bytes are read in by a
     * normal memory read sequence.
     *
     * @param data instruction signaled by this interrupt
     */
    @Override
    public void signalInterrupt(byte[] data) {
        short b1 = (data.length >= 1) ? data[0] : 0;
        short b2 = (data.length >= 2) ? data[1] : 0;
        short b3 = (data.length >= 3) ? data[2] : 0;
        cpu.interrupt(b1, b2, b3);
    }

    @Override
    public int getCPUFrequency() {
        return clockFrequency;
    }
}
