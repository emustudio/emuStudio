/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.plugins.device.zxspectrum.bus.api.JoystickKeys;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.RomOverlay;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Bus with 64 kB of memory and one device per port, whose time passes only by {@link #passCycles(long)}.
 */
public class BusStub implements ZxSpectrumBus {
    final Map<Integer, DeviceContext<Byte>> ports = new ConcurrentHashMap<>();
    final Map<Integer, Integer> joysticks = new ConcurrentHashMap<>();
    final List<CPUListener> cpuListeners = new CopyOnWriteArrayList<>();
    final List<PassedCyclesListener> cyclesListeners = new CopyOnWriteArrayList<>();
    final List<MemoryListener> memoryListeners = new CopyOnWriteArrayList<>();
    final byte[] memory = new byte[0x10000];
    final Map<Integer, Integer> snow = new ConcurrentHashMap<>(); // line * 32 + column -> pixels and attribute
    volatile CPU.RunState runState = CPU.RunState.STATE_STOPPED_BREAK;
    int frameCycle;
    int screenDelay;
    int interrupts;
    int cancelledInterrupts;
    Boolean tapeEar; // null = not driven
    private final ModelProfile profile;

    public BusStub(ModelProfile profile) {
        this.profile = profile;
    }

    void passCycles(long cycles) {
        frameCycle = (int) ((frameCycle + cycles) % profile.frameTstates);
        cyclesListeners.forEach(listener -> listener.passedCycles(cycles));
    }

    void write(int address, int value) {
        memory[address] = (byte) value;
        memoryListeners.forEach(listener -> listener.memoryChanged(address, address));
    }

    @Override
    public ModelProfile getProfile() {
        return profile;
    }

    @Override
    public int getFrameCycle() {
        return frameCycle;
    }

    @Override
    public int getScreenCycle() {
        return frameCycle - screenDelay;
    }

    @Override
    public boolean attachDevice(int port, DeviceContext<Byte> device) {
        ports.put(port, device);
        return true;
    }

    @Override
    public void detachDevice(int port, DeviceContext<Byte> device) {
        ports.remove(port, device);
    }

    @Override
    public void detachDevice(int port) {
        throw new AssertionError("It could detach other devices");
    }

    @Override
    public byte readScreenMemory(int address) {
        return memory[address];
    }

    @Override
    public int fetchScreen(int y, int column) {
        int cell = (memory[ModelProfile.bitmapAddress(y, column)] & 0xFF) << 8
                | memory[ModelProfile.attributeAddress(y, column)] & 0xFF;
        return snow.getOrDefault(y * 32 + column, cell);
    }

    @Override
    public void setJoystickInput(int joystick, int directions) {
        joysticks.put(joystick, directions);
    }

    @Override
    public void setJoystickKeys(JoystickKeys keys) {
        throw new UnsupportedOperationException();
    }

    @Override
    public JoystickKeys getJoystickKeys() {
        return null;
    }

    @Override
    public void setRomOverlay(RomOverlay overlay) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean isRomOverlaid() {
        return false;
    }

    @Override
    public boolean isPagingLocked() {
        return false;
    }

    @Override
    public boolean isTapeEarHigh() {
        return Boolean.TRUE.equals(tapeEar);
    }

    @Override
    public boolean isTapeEarDriven() {
        return tapeEar != null;
    }

    @Override
    public void releaseTapeEarLine() {
        tapeEar = null;
    }

    @Override
    public Byte read(int address) {
        throw new AssertionError("Reading as the CPU takes time");
    }

    @Override
    public Byte[] read(int address, int count) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void write(int address, Byte value) {
        throw new AssertionError("Writing as the CPU takes time");
    }

    @Override
    public void write(int address, Byte[] values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Byte peek(int address) {
        return memory[address];
    }

    @Override
    public Class<Byte> getCellType() {
        return Byte.class;
    }

    @Override
    public void addMemoryListener(MemoryListener listener) {
        memoryListeners.add(listener);
    }

    @Override
    public void removeMemoryListener(MemoryListener listener) {
        memoryListeners.remove(listener);
    }

    @Override
    public void signalInterrupt(byte[] data) {
        interrupts++;
    }

    @Override
    public void cancelInterrupt() {
        cancelledInterrupts++;
    }

    @Override
    public void signalNonMaskableInterrupt() {
        throw new UnsupportedOperationException();
    }

    @Override
    public void addWaitStates(int cycles) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void setInternalCyclesListener(InternalCyclesListener listener) {
        throw new UnsupportedOperationException();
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
        throw new UnsupportedOperationException();
    }

    @Override
    public double getMeasuredFrequencyKHz() {
        return Double.NaN;
    }

    @Override
    public boolean isPassedCyclesSupported() {
        return true;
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
