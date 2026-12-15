/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.FrequencyCalculator;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import javax.annotation.concurrent.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

@ThreadSafe
public final class ContextZ80Impl extends AbstractCPUContext implements ContextZ80 {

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
    private volatile int clockFrequencyKHz;
    private final ConcurrentMap<Integer, DeviceContext<Integer, Integer>> ports = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<IntConsumer> m1FetchListeners = new CopyOnWriteArrayList<>();
    private boolean startupLogged;

    public ContextZ80Impl() {
        this(DEFAULT_FREQUENCY_KHZ);
    }

    ContextZ80Impl(int frequency) {
        setCPUFrequency(frequency);
    }

    @Override
    public void setCPUFrequency(int frequency) {
        if (frequency <= 0) {
            throw new IllegalArgumentException("Invalid CPU frequency (expected > 0): " + frequency);
        }
        clockFrequencyKHz = frequency;
    }

    @Override
    public String getName() {
        return "Z80";
    }

    public void setEngine(EmulatorEngine engine) {
        this.engine = engine;
    }

    @Override
    public void addM1FetchListener(IntConsumer listener) {
        m1FetchListeners.addIfAbsent(Objects.requireNonNull(listener));
    }

    @Override
    public void removeM1FetchListener(IntConsumer listener) {
        m1FetchListeners.remove(listener);
    }

    void notifyM1Fetch(int address) {
        if (!m1FetchListeners.isEmpty()) {
            m1FetchListeners.forEach(listener -> listener.accept(address));
        }
    }

    @Override
    public boolean attachDevice(int port, DeviceContext<Integer, Integer> device) {
        DeviceContext<Integer, Integer> owner = ports.putIfAbsent(port, device);
        if (owner != null) {
            LOGGER.warn("Z80 I/O port {} rejected {}. Current owner is {}.",
                    String.format("0x%02X", port), device.getName(), owner.getName());
            return false;
        }
        LOGGER.debug("[port={},device={}] Device was attached to CPU", port, device.getName());
        return true;
    }

    @Override
    public void detachDevice(int port) {
        if (ports.remove(port) != null) {
            LOGGER.debug("Detached device from port {}", port);
        }
    }

    @Override
    public void detachDevice(int port, DeviceContext<Integer, Integer> device) {
        ports.computeIfPresent(port, (key, owner) -> owner == device ? null : owner);
    }

    void detachAllDevices() {
        ports.clear();
    }

    byte readIO(int port) {
        DeviceContext<Integer, Integer> device = ports.get(port & 0xFF);
        return device != null && device.acceptsRead(port) ? device.readData(port).byteValue() : (byte) 0xFF;
    }

    void writeIO(int port, byte data) {
        DeviceContext<Integer, Integer> device = ports.get(port & 0xFF);
        if (device != null && device.acceptsWrite(port)) device.writeData(port, data & 0xFF);
    }

    synchronized void logStartupPorts() {
        if (startupLogged) return;
        startupLogged = true;
        if (!LOGGER.isInfoEnabled()) return;
        Map<String, List<Integer>> byDevice = new LinkedHashMap<>();
        new TreeMap<>(ports).forEach((port, device) -> byDevice
                .computeIfAbsent(device.getName(), name -> new ArrayList<>()).add(port));
        StringJoiner assignments = new StringJoiner(System.lineSeparator() + "  ").setEmptyValue("none");
        byDevice.forEach((name, addresses) -> assignments.add(describePorts(addresses) + " -> " + name));
        LOGGER.info("Z80 I/O ports{}  {}", System.lineSeparator(), assignments);
    }

    private static String describePorts(List<Integer> addresses) {
        int first = addresses.get(0);
        int last = addresses.get(addresses.size() - 1);
        if (first != last && addresses.size() == last - first + 1) {
            return String.format("0x%02X–0x%02X", first, last);
        }
        return addresses.stream().map(port -> String.format("0x%02X", port)).collect(Collectors.joining("/"));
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
