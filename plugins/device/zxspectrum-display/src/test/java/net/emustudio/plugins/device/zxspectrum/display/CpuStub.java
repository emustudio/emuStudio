/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.zxspectrum.display;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Z80 which remembers attached devices, listeners and interrupts.
 */
public class CpuStub implements ContextZ80 {
    final Map<Integer, DeviceContext<Byte>> ports = new ConcurrentHashMap<>();
    final List<CPUListener> cpuListeners = new CopyOnWriteArrayList<>();
    final List<PassedCyclesListener> cyclesListeners = new CopyOnWriteArrayList<>();
    final AtomicInteger interrupts = new AtomicInteger();
    private final boolean passedCyclesSupported;
    volatile CPU.RunState runState = CPU.RunState.STATE_STOPPED_BREAK;

    public CpuStub(boolean passedCyclesSupported) {
        this.passedCyclesSupported = passedCyclesSupported;
    }

    void passCycles(long cycles) {
        for (PassedCyclesListener listener : cyclesListeners) {
            listener.passedCycles(cycles);
        }
    }

    @Override
    public boolean attachDevice(int port, DeviceContext<Byte> device) {
        return ports.putIfAbsent(port, device) == null;
    }

    @Override
    public void detachDevice(int port) {
        ports.remove(port);
    }

    @Override
    public void signalInterrupt(byte[] data) {
        if (data.length != 0) {
            throw new AssertionError("The ULA puts nothing on the data bus");
        }
        interrupts.incrementAndGet();
    }

    @Override
    public void signalNonMaskableInterrupt() {
        throw new AssertionError("The ULA does not use NMI");
    }

    @Override
    public CPU.RunState getRunState() {
        return runState;
    }

    @Override
    public int getInstructionLocation() {
        return 0;
    }

    @Override
    public Decoder getDecoder() {
        return null;
    }

    @Override
    public double getTargetFrequencyKHz() {
        return 3500;
    }

    @Override
    public void setTargetFrequencyKHz(double frequencyKHz) {
        throw new AssertionError("The ULA does not change the frequency");
    }

    @Override
    public double getMeasuredFrequencyKHz() {
        return Double.NaN;
    }

    @Override
    public boolean isPassedCyclesSupported() {
        return passedCyclesSupported;
    }

    @Override
    public void addCPUListener(CPUListener listener) {
        cpuListeners.add(listener);
    }

    @Override
    public void removeCPUListener(CPUListener listener) {
        cpuListeners.remove(listener);
    }

    @Override
    public void addPassedCyclesListener(PassedCyclesListener listener) {
        cyclesListeners.add(listener);
    }

    @Override
    public void removePassedCyclesListener(PassedCyclesListener listener) {
        cyclesListeners.remove(listener);
    }
}
