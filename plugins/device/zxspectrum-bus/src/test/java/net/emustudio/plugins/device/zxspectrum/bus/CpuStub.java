/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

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

/**
 * Z80 which remembers attached devices, listeners and wait states.
 */
public class CpuStub implements ContextZ80 {
    final Map<Integer, DeviceContext<Byte>> ports = new ConcurrentHashMap<>();
    final List<CPUListener> cpuListeners = new CopyOnWriteArrayList<>();
    final List<PassedCyclesListener> cyclesListeners = new CopyOnWriteArrayList<>();
    InternalCyclesListener internalCyclesListener;
    int waitStates;
    private final boolean passedCyclesSupported;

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
        throw new AssertionError("The bus does not interrupt by itself");
    }

    @Override
    public void cancelInterrupt() {
        throw new AssertionError("The bus does not interrupt by itself");
    }

    @Override
    public void signalNonMaskableInterrupt() {
        throw new AssertionError("The bus does not interrupt by itself");
    }

    @Override
    public void addWaitStates(int cycles) {
        waitStates += cycles;
        passCycles(cycles);
    }

    @Override
    public void setInternalCyclesListener(InternalCyclesListener listener) {
        internalCyclesListener = listener;
    }

    @Override
    public CPU.RunState getRunState() {
        return CPU.RunState.STATE_STOPPED_BREAK;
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
        throw new AssertionError("The bus does not change the frequency");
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
