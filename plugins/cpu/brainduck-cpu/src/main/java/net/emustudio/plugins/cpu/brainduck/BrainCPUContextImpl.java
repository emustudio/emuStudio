/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;



import java.util.Objects;

class BrainCPUContextImpl extends AbstractCPUContext implements BrainCPUContext {
    @Override
    public String getName() {
        return "BrainDuck CPU";
    }


    private volatile EmulatorEngine engine;

    void setEngine(EmulatorEngine engine) {
        this.engine = engine;
    }

    @Override
    public int getInstructionLocation() {
        return engine == null ? -1 : engine.IP;
    }

    private DeviceContext<Byte, Byte> device;

    BrainCPUContextImpl() {
        device = null;
    }

    @Override
    public void attachDevice(DeviceContext<Byte, Byte> device) {
        this.device = Objects.requireNonNull(device);
    }

    @Override
    public void detachDevice() {
        device = null;
    }

    /**
     * Write a value into attached device.
     *
     * @param data value that will be written into the device
     */
    public void writeToDevice(byte data) {
        DeviceContext<Byte, Byte> tmp = device;
        if (tmp == null) {
            return;
        }
        tmp.writeData(0, data);
    }

    /**
     * Read a value from the attached device.
     * <p>
     * If the device doesn't have anything to send, a zero (0) might be considered
     * as the signal.
     *
     * @return value from the device, or 0 if the device is null or there's anything
     */
    public byte readFromDevice() {
        DeviceContext<Byte, Byte> tmp = device;
        if (tmp == null) {
            return 0;
        }
        Byte value = tmp.readData(0);
        return (value == null) ? 0 : value;
    }

    @Override
    public boolean isPassedCyclesSupported() {
        return false;
    }

    @Override
    public void addPassedCyclesListener(PassedCyclesListener passedCyclesListener) {

    }

    @Override
    public void removePassedCyclesListener(PassedCyclesListener passedCyclesListener) {

    }
}
