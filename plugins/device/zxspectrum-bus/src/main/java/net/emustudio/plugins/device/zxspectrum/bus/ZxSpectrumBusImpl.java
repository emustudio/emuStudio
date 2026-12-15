/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.DecodedPortContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.SpectrumRomOverlay;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import javax.annotation.concurrent.NotThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Connects the ZX Spectrum CPU, memory, and devices.
 *
 * <p>The active {@link ModelProfile} supplies memory and I/O contention, floating-bus
 * sampling, and interrupt timing. This memory context proxies CPU accesses to the backing
 * byte memory while keeping cycle counters and device attachments local to the virtual computer.
 */
@NotThreadSafe
public class ZxSpectrumBusImpl extends AbstractMemoryContext<Byte> implements ZxSpectrumBus {
    private static final Logger LOGGER = LoggerFactory.getLogger(ZxSpectrumBusImpl.class);
    private static final int IO_PORTS = 0x100;

    private final ModelProfile profile;
    private final IntConsumer m1FetchListener = this::onM1Fetch;

    private ContextZ80 cpu;
    private MemoryContext<Byte> memory;
    private SpectrumMemory mappedMemory;
    private volatile SpectrumRomOverlay romOverlay;
    private volatile int kempstonState;
    // Null means the cassette player has released EAR and the line reads idle low.
    private volatile Byte tapeEarData;

    private long frameCycles;
    private boolean startupPortsLogged;

    private final List<DeviceContext<Integer, Integer>> attachedDevices = new ArrayList<>(Collections.nCopies(IO_PORTS, null));
    private final Map<Integer, List<DecodedPortContext>> decodedAttachments = new HashMap<>();
    private final Set<CPUContext.PassedCyclesListener> deferredListeners = new HashSet<>();
    private final Set<CPUContext.CPUListener> deferredCPUListeners = new HashSet<>();

    public ZxSpectrumBusImpl() {
        this(ModelProfile.DEFAULT);
    }

    public ZxSpectrumBusImpl(ModelProfile profile) {
        this.profile = Objects.requireNonNull(profile);
    }

    public void initialize(ContextZ80 cpu, MemoryContext<Byte> memory) {
        initialize(cpu, memory, null);
    }

    void initialize(ContextZ80 cpu, MemoryContext<Byte> memory, byte[][] rom) {
        this.cpu = Objects.requireNonNull(cpu);
        this.memory = Objects.requireNonNull(memory);
        this.mappedMemory = rom == null ? null : new SpectrumMemory(profile, memory, rom);
        tapeEarData = null;

        cpu.setInterruptDuration(profile.interruptTstates);
        attachPortDispatchers();

        deferredListeners.forEach(cpu::addPassedCyclesListener);
        cpu.addPassedCyclesListener(this);
        deferredCPUListeners.forEach(cpu::addCPUListener);
        cpu.addM1FetchListener(m1FetchListener);

        deferredListeners.clear();
        deferredCPUListeners.clear();
    }

    @Override
    public ModelProfile getProfile() {
        return profile;
    }

    @Override public CPU.RunState getRunState() { return cpu.getRunState(); }
    @Override public int getInstructionLocation() { return cpu.getInstructionLocation(); }
    @Override public float getCpuFrequencyKhz() { return cpu.getCpuFrequencyKhz(); }

    @Override
    public void addM1FetchListener(IntConsumer listener) {
        cpu.addM1FetchListener(listener);
    }

    @Override
    public void removeM1FetchListener(IntConsumer listener) {
        cpu.removeM1FetchListener(listener);
    }

    @Override public void addCPUListener(CPUContext.CPUListener listener) {
        if (cpu == null) deferredCPUListeners.add(Objects.requireNonNull(listener));
        else cpu.addCPUListener(listener);
    }

    @Override public void removeCPUListener(CPUContext.CPUListener listener) {
        if (cpu == null) deferredCPUListeners.remove(listener);
        else cpu.removeCPUListener(listener);
    }

    public void reset() {
        // The ULA frame/interrupt clock also restarts at zero when the virtual computer is reset.
        frameCycles = 0;
        kempstonState = 0;
        if (mappedMemory != null) {
            mappedMemory.reset();
            notifyMemoryContentChanged(-1);
        }
        SpectrumRomOverlay overlay = romOverlay;
        if (overlay != null) {
            overlay.reset();
        }
        if (cpu != null && !startupPortsLogged) {
            startupPortsLogged = true;
            logStartupPorts();
        }
    }

    private void logStartupPorts() {
        if (!LOGGER.isInfoEnabled()) return;
        Map<Integer, DeviceContext<Integer, Integer>> exclusive = new HashMap<>();
        for (int port = 0; port < attachedDevices.size(); port++) {
            DeviceContext<Integer, Integer> device = attachedDevices.get(port);
            if (device != null) {
                exclusive.put(port, device);
            }
        }

        String decoded = describePortAssignments(decodedAttachments, attachments -> attachments.stream()
                .map(Context::getName)
                .collect(Collectors.joining(" + ")));
        LOGGER.info("ZX Spectrum bus I/O ports{}  {}", System.lineSeparator(),
                describePortAssignments(exclusive, DeviceContext::getName));
        LOGGER.info("ZX Spectrum bus low-byte slots with address decoding{}  {}", System.lineSeparator(), decoded);
    }

    private static <T> String describePortAssignments(Map<Integer, T> ports, Function<T, String> ownerName) {
        Map<String, List<Integer>> byDevice = new LinkedHashMap<>();
        new TreeMap<>(ports).forEach((port, device) -> byDevice
                .computeIfAbsent(ownerName.apply(device), name -> new ArrayList<>()).add(port));
        StringJoiner assignments = new StringJoiner(System.lineSeparator() + "  ").setEmptyValue("none");
        byDevice.forEach((name, addresses) -> assignments.add(describePorts(addresses) + " -> " + name));
        return assignments.toString();
    }

    private static String describePorts(List<Integer> addresses) {
        int first = addresses.get(0);
        int last = addresses.get(addresses.size() - 1);
        if (first != last && addresses.size() == last - first + 1) {
            return String.format("0x%02X–0x%02X", first, last);
        }
        int variableBits = addresses.stream().reduce(0, (bits, address) -> bits | (first ^ address));
        if (addresses.size() > 1 && addresses.size() == 1 << Integer.bitCount(variableBits)) {
            int mask = 0xFF ^ variableBits;
            return String.format("(port & 0x%02X) == 0x%02X", mask, first & mask);
        }
        return addresses.stream().map(port -> String.format("0x%02X", port)).collect(Collectors.joining("/"));
    }

    @Override
    public boolean attachDevice(int port, DeviceContext<Integer, Integer> device) {
        Objects.requireNonNull(device);
        int lowPort = port & 0xFF;
        DeviceContext<Integer, Integer> owner = attachedDevices.get(lowPort);
        if (owner != null) {
            throw portConflict(lowPort, device, owner);
        }
        attachedDevices.set(lowPort, device);
        return true;
    }

    @Override
    public boolean attachDecodedDevice(int port, DecodedPortContext device) {
        decodedAttachments.computeIfAbsent(port & 0xFF, key -> new ArrayList<>()).add(Objects.requireNonNull(device));
        return true;
    }

    @Override
    public <T extends Context> Optional<T> findAttachedDevice(Class<T> deviceType) {
        return Stream.concat(attachedDevices.stream(), decodedAttachments.values().stream().flatMap(List::stream))
                .filter(deviceType::isInstance)
                .map(deviceType::cast)
                .findFirst();
    }

    @Override
    public void detachDevice(int port) {
        attachedDevices.set(port, null);
    }

    @Override
    public void detachDevice(int port, DeviceContext<Integer, Integer> device) {
        int lowPort = port & 0xFF;
        List<DecodedPortContext> attachments = decodedAttachments.get(lowPort);
        if (attachments != null && attachments.removeIf(attachment -> attachment == device)) {
            if (attachments.isEmpty()) {
                decodedAttachments.remove(lowPort);
            }
        } else if (attachedDevices.get(lowPort) == device) {
            detachDevice(lowPort);
        }
    }

    @Override
    public void signalNonMaskableInterrupt() {
        cpu.signalNonMaskableInterrupt();
    }

    @Override
    public void addCycles(long tStates) {
        cpu.addCycles(tStates);
    }

    @Override
    public void signalInterrupt(byte[] data) {
        cpu.signalInterrupt(data);
    }

    @Override
    public void clearInterrupt() {
        cpu.clearInterrupt();
    }

    @Override
    public byte readMemoryNotContended(int location) {
        return peek(location);
    }

    @Override
    public byte readScreenMemory(int location) {
        return mappedMemory == null ? memory.peek(location) : mappedMemory.readScreen(location);
    }

    @Override
    public void setRomOverlay(SpectrumRomOverlay overlay) {
        romOverlay = overlay;
    }

    @Override
    public void setJoystickInput(int port, int directions) {
        if (profile.joystick == ModelProfile.Joystick.GAMA) {
            mappedMemory.setParallelJoystick(port, directions);
        } else {
            kempstonState = Math.max(directions, 0);
        }
    }

    private void onM1Fetch(int address) {
        SpectrumRomOverlay overlay = romOverlay;
        if (overlay != null) {
            boolean wasActive = overlay.isActive();
            overlay.opcodeFetch(address, mappedMemory != null && mappedMemory.isBasicRomSelected());
            if (wasActive != overlay.isActive()) {
                notifyMemoryContentChanged(0, 0x3FFF);
            }
        }
    }

    @Override
    public Byte peek(int location) {
        SpectrumRomOverlay overlay = romOverlay;
        if (location < SpectrumMemory.BANK_SIZE && overlay != null && overlay.isActive()) {
            return overlay.readRom(location);
        }
        return mappedMemory == null ? memory.peek(location) : mappedMemory.read(location);
    }

    @Override
    public void writeMemoryNotContended(int location, byte data) {
        if (mappedMemory == null) {
            memory.write(location, data);
        } else if (mappedMemory.write(location, data)) {
            notifyMemoryContentChanged(location);
        }
    }

    @Override
    public void passedCycles(int location, int cycles) {
        int maskedLocation = location & 0xFFFF;
        for (int i = 0; i < cycles; i++) {
            applyMemoryContention(maskedLocation);
        }
    }

    @Override
    public void addPassedCyclesListener(CPUContext.PassedCyclesListener passedCyclesListener) {
        if (cpu == null) {
            deferredListeners.add(passedCyclesListener);
        } else {
            cpu.addPassedCyclesListener(passedCyclesListener);
        }
    }

    @Override
    public void removePassedCyclesListener(CPUContext.PassedCyclesListener passedCyclesListener) {
        if (cpu == null) {
            deferredListeners.remove(passedCyclesListener);
        } else {
            cpu.removePassedCyclesListener(passedCyclesListener);
        }
    }

    @Override
    public int getCPUFrequency() {
        if (cpu == null) {
            throw new IllegalStateException("ZX Spectrum bus is not initialized");
        }
        return cpu.getCPUFrequency();
    }

    @Override
    public Byte readData(int address) {
        return Objects.requireNonNullElse(tapeEarData, (byte) 0);
    }

    @Override
    public void writeData(int address, Byte data) {
        tapeEarData = Objects.requireNonNull(data);
    }

    @Override
    public void releaseTapeEarLine() {
        tapeEarData = null;
    }

    @Override
    public boolean isTapeEarDriven() {
        return tapeEarData != null;
    }

    @Override
    public Byte read(int location) {
        applyMemoryContention(location);
        return mappedMemory == null ? memory.read(location) : peek(location);
    }

    @Override
    public Byte[] read(int location, int count) {
        applyMemoryContention(location);
        if (mappedMemory == null) {
            return memory.read(location, count);
        }
        Objects.checkIndex(location, getSize());
        Byte[] result = new Byte[Math.min(count, getSize() - location)];
        for (int i = 0; i < result.length; i++) {
            result[i] = peek(location + i);
        }
        return result;
    }

    @Override
    public void write(int location, Byte data) {
        applyMemoryContention(location);
        writeMemoryNotContended(location, data);
    }

    @Override
    public void write(int location, Byte[] data, int count) {
        applyMemoryContention(location);
        if (mappedMemory == null) {
            memory.write(location, data, count);
            return;
        }
        Objects.checkFromIndexSize(location, count, getSize());
        Objects.checkFromIndexSize(0, count, data.length);
        int first = -1;
        int last = -1;
        try {
            for (int i = 0; i < count; i++) {
                int address = location + i;
                if (mappedMemory.write(address, data[i])) {
                    if (first < 0) first = address;
                    last = address;
                }
            }
        } finally {
            if (first >= 0) notifyMemoryContentChanged(first, last);
        }
    }

    @Override
    public Class<Byte> getCellTypeClass() {
        return Byte.class;
    }

    @Override public Class<Byte> getReadType() { return Byte.class; }
    @Override public Class<Byte> getWriteType() { return Byte.class; }

    @Override
    public String getName() {
        return "ZX-Spectrum Bus";
    }

    @Override
    public void clear() {
        memory.clear();
        if (mappedMemory != null) {
            notifyMemoryContentChanged(-1);
        }
    }

    @Override
    public int getSize() {
        return mappedMemory == null ? memory.getSize() : 0x10000;
    }

    @Override
    public void addMemoryListener(MemoryListener listener) {
        if (mappedMemory == null) memory.addMemoryListener(listener);
        else super.addMemoryListener(listener);
    }

    @Override
    public void removeMemoryListener(MemoryListener listener) {
        if (mappedMemory == null) memory.removeMemoryListener(listener);
        else super.removeMemoryListener(listener);
    }

    @Override
    public void setMemoryNotificationsEnabled(boolean enabled) {
        if (mappedMemory == null) memory.setMemoryNotificationsEnabled(enabled);
        else super.setMemoryNotificationsEnabled(enabled);
    }

    @Override
    public boolean areMemoryNotificationsEnabled() {
        return mappedMemory == null ? memory.areMemoryNotificationsEnabled() : super.areMemoryNotificationsEnabled();
    }

    public void destroy() {
        ContextZ80 tmp = cpu;
        if (tmp != null) {
            tmp.removeM1FetchListener(m1FetchListener);
            tmp.removePassedCyclesListener(this);
        }
        decodedAttachments.clear();
        Collections.fill(attachedDevices, null);
    }

    private void applyMemoryContention(int location) {
        if (isContended(location)) {
            addWaitStates(profile.contentionDelayAt(frameCycles));
        }
    }

    private void addWaitStates(int cycles) {
        if (cycles > 0) {
            cpu.addCycles(cycles);
        }
    }

    private boolean isContended(int location) {
        return mappedMemory == null ? profile.isContendedMemoryAddress(location) : mappedMemory.isContended(location);
    }

    private IllegalStateException portConflict(int port, DeviceContext<Integer, Integer> requester, DeviceContext<Integer, Integer> owner) {
        String message = String.format("ZX Spectrum bus I/O port 0x%02X rejected %s. Current owner is %s.",
                port, requester.getName(), owner.getName());
        LOGGER.warn(message);
        return new IllegalStateException(message);
    }

    private void attachPortDispatchers() {
        for (int lowPort = 0; lowPort < IO_PORTS; lowPort++) {
            if (!cpu.attachDevice(lowPort, new PortDispatcher(lowPort))) {
                throw new RuntimeException("Could not attach ZX Spectrum bus dispatcher to CPU port " + lowPort);
            }
        }
    }

    @Override
    public void passedCycles(long tstates) {
        frameCycles = (frameCycles + tstates) % profile.displayFrameTstates;
    }

    /**
     * Routes one CPU low-byte slot and uses the full address for contention and device decoding.
     * Unclaimed reads sample the floating bus.
     */
    private class PortDispatcher implements DeviceContext<Integer, Integer> {
        @Override public Class<Integer> getReadType() { return Integer.class; }
        @Override public Class<Integer> getWriteType() { return Integer.class; }

        // Sample on the last T-state of the 4T I/O read cycle, after contention.
        private static final int IO_READ_SAMPLE_OFFSET = 3;
        private final int lowPort;

        private PortDispatcher(int lowPort) {
            this.lowPort = lowPort;
        }

        @Override
        public Integer readData(int portAddress) {
            applyPortContention(portAddress);
            int internal = mappedMemory == null ? -1 : mappedMemory.readPort(portAddress);
            if (internal >= 0) {
                return internal;
            }
            if (isKempstonPort(portAddress)) {
                return kempstonState;
            }
            DeviceContext<Integer, Integer> device = attachedDevices.get(lowPort);
            int data = device == null ? 0xFF : device.readData(portAddress) & 0xFF;
            boolean driven = device != null;
            // On an overlapping read (for example, ULA and AY), a low bit from either device wins.
            for (DecodedPortContext attachment : decodedAttachments.getOrDefault(lowPort, List.of())) {
                if (attachment.acceptsRead(portAddress)) {
                    data &= attachment.readData(portAddress);
                    driven = true;
                }
            }
            return driven ? data : readFloatingBus();
        }

        @Override
        public void writeData(int portAddress, Integer data) {
            applyPortContention(portAddress);
            boolean motorPortLocked = mappedMemory != null && mappedMemory.motorPortLocked(portAddress);
            if (mappedMemory != null && mappedMemory.writePagingPort(portAddress, data)) {
                notifyMemoryContentChanged(-1);
            }
            DeviceContext<Integer, Integer> device = attachedDevices.get(lowPort);
            if (device != null) {
                device.writeData(portAddress, data);
            }
            if (!motorPortLocked) {
                for (DecodedPortContext attachment : decodedAttachments.getOrDefault(lowPort, List.of())) {
                    if (attachment.acceptsWrite(portAddress)) {
                        attachment.writeData(portAddress, data);
                    }
                }
            }
        }

        @Override
        public String getName() {
            return ZxSpectrumBusImpl.this.getName();
        }

        private void applyPortContention(int portAddress) {
            addWaitStates(profile.portContentionDelay(frameCycles, portAddress, isContended(portAddress)));
        }

        private boolean isKempstonPort(int address) {
            switch (profile.paging) {
                case TIMEX: return (address & 0x20) == 0;
                case PENTAGON:
                    SpectrumRomOverlay overlay = romOverlay;
                    return lowPort == 0x1F && (overlay == null || !overlay.isActive());
                default: return false;
            }
        }

        private int readFloatingBus() {
            long sampleCycle = (frameCycles + IO_READ_SAMPLE_OFFSET) % profile.displayFrameTstates;
            long visibleCycles = sampleCycle - profile.firstFloatingBusTstate;
            if (visibleCycles < 0) {
                return profile.undrivenBusDataByte;
            }

            int line = (int) (visibleCycles / profile.displayLineTstates);
            int cycleInLine = (int) (visibleCycles % profile.displayLineTstates);
            if (line < 0 || line >= profile.screenHeightPixels || !profile.isFloatingBusDrivenAtCycle(cycleInLine)) {
                return profile.undrivenBusDataByte;
            }

            int column = profile.floatingBusColumnAt(cycleInLine);
            int floatingBusAddress = profile.isFloatingBusAttributePhase(cycleInLine)
                    ? profile.attributeAddressAt(line, column)
                    : profile.screenAddressAt(line, column);

            return Byte.toUnsignedInt(mappedMemory == null
                    ? memory.read(floatingBusAddress) : mappedMemory.readScreen(floatingBusAddress));
        }
    }
}
