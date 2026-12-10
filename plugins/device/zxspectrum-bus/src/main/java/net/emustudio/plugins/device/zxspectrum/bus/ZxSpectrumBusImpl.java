/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.DecodedPortContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.cpu.zilogZ80.api.OpcodeMemory;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.SpectrumRomOverlay;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import javax.annotation.concurrent.NotThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Function;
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
public class ZxSpectrumBusImpl extends AbstractMemoryContext<Byte> implements ZxSpectrumBus, OpcodeMemory {
    private static final Logger LOGGER = LoggerFactory.getLogger(ZxSpectrumBusImpl.class);
    private static final int IO_PORTS = 0x100;

    private final ModelProfile profile;
    private final int displayLineTstates;
    private final int displayFrameTstates;
    private final long firstFloatingBusTstate;

    private ContextZ80 cpu;
    private MemoryContext<Byte> memory;
    private SpectrumMemory mappedMemory;
    private volatile SpectrumRomOverlay romOverlay;
    private volatile int kempstonState;
    // Last tape bit driven onto the bus by the cassette player.
    private volatile byte busData;
    // True only while the tape deck actively drives EAR. When false, port 0xFE bit 6 must read
    // idle low without injecting another tape edge into the timing stream.
    private volatile boolean tapeEarLineDriven;

    private long frameCycles;
    private boolean startupPortsLogged;

    private final List<DeviceContext<Integer, Integer>> attachedDevices = new ArrayList<>(Collections.nCopies(IO_PORTS, null));
    private final Map<Integer, List<DecodedPortContext>> decodedAttachments = new HashMap<>();
    private final Map<Integer, DeviceContext<Integer, Integer>> deferredAttachments = new HashMap<>();
    private final Set<CPUContext.PassedCyclesListener> deferredListeners = new HashSet<>();
    private final Set<CPUContext.CPUListener> deferredCPUListeners = new HashSet<>();

    public ZxSpectrumBusImpl() {
        this(ModelProfile.DEFAULT);
    }

    public ZxSpectrumBusImpl(ModelProfile profile) {
        this.profile = Objects.requireNonNull(profile);
        this.displayLineTstates = profile.displayLineTstates;
        this.displayFrameTstates = profile.displayFrameTstates;
        this.firstFloatingBusTstate = profile.firstFloatingBusTstate;
    }

    public void initialize(ContextZ80 cpu, MemoryContext<Byte> memory) {
        initialize(cpu, memory, null);
    }

    void initialize(ContextZ80 cpu, MemoryContext<Byte> memory, byte[][] rom) {
        this.cpu = Objects.requireNonNull(cpu);
        this.memory = Objects.requireNonNull(memory);
        this.mappedMemory = rom == null ? null : new SpectrumMemory(profile, memory, rom);
        this.busData = 0;
        this.tapeEarLineDriven = false;

        // Configure the CPU interrupt pulse from the active model.
        cpu.setInterruptDuration(profile.interruptTstates);

        attachPortDispatchers();

        for (Map.Entry<Integer, DeviceContext<Integer, Integer>> attachment : deferredAttachments.entrySet()) {
            registerDevice(attachment.getKey(), attachment.getValue());
        }
        for (CPUContext.PassedCyclesListener listener : deferredListeners) {
            cpu.addPassedCyclesListener(listener);
        }
        cpu.addPassedCyclesListener(this);
        deferredCPUListeners.forEach(cpu::addCPUListener);

        deferredAttachments.clear();
        deferredListeners.clear();
        deferredCPUListeners.clear();
    }

    @Override
    public ModelProfile getProfile() {
        return profile;
    }

    @Override public net.emustudio.emulib.plugin.cpu.CPU.RunState getRunState() { return cpu.getRunState(); }
    @Override public int getInstructionLocation() { return cpu.getInstructionLocation(); }
    @Override public float getCpuFrequencyKhz() { return cpu.getCpuFrequencyKhz(); }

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
        DeviceContext<Integer, Integer> checked = Objects.requireNonNull(device);
        int lowPort = port & 0xFF;
        if (cpu == null) {
            DeviceContext<Integer, Integer> old = deferredAttachments.putIfAbsent(lowPort, checked);
            if (old != null) {
                throw portConflict(lowPort, checked, old);
            }
        } else {
            registerDevice(lowPort, checked);
        }
        return true;
    }

    @Override
    public boolean attachDecodedDevice(int port, DecodedPortContext device) {
        decodedAttachments.computeIfAbsent(port & 0xFF, key -> new ArrayList<>()).add(Objects.requireNonNull(device));
        return true;
    }

    @Override
    public <T extends Context> Optional<T> findAttachedDevice(Class<T> deviceType) {
        return Stream.of(attachedDevices.stream(), deferredAttachments.values().stream(),
                        decodedAttachments.values().stream().flatMap(List::stream))
                .flatMap(devices -> devices)
                .filter(deviceType::isInstance)
                .map(deviceType::cast)
                .findFirst();
    }

    @Override
    public void detachDevice(int port) {
        deferredAttachments.remove(port);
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
        } else if (attachedDevices.get(lowPort) == device || deferredAttachments.get(lowPort) == device) {
            detachDevice(lowPort);
        }
    }

    @Override
    public void setCPUFrequency(int freq) {
        ContextZ80 cpu = this.cpu;
        if (cpu != null) {
            cpu.setCPUFrequency(freq);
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

    @Override
    public byte readOpcode(int address) {
        SpectrumRomOverlay overlay = romOverlay;
        if (overlay != null) {
            boolean wasActive = overlay.isActive();
            overlay.opcodeFetch(address, mappedMemory != null && mappedMemory.isBasicRomSelected());
            if (wasActive != overlay.isActive()) {
                notifyMemoryContentChanged(0, 0x3FFF);
            }
        }
        return read(address);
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
        return tapeEarLineDriven ? busData : (byte) 0;
    }

    @Override
    public void writeData(int address, Byte data) {
        this.busData = data;
        this.tapeEarLineDriven = true;
    }

    @Override
    public void releaseTapeEarLine() {
        this.tapeEarLineDriven = false;
    }

    @Override
    public boolean isTapeEarDriven() {
        return tapeEarLineDriven;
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
            tmp.removePassedCyclesListener(this);
        }
        deferredAttachments.clear();
        decodedAttachments.clear();
        Collections.fill(attachedDevices, null);
    }

    private void applyMemoryContention(int location) {
        if (isContended(location)) {
            int cycles = profile.contentionDelayAt(frameCycles);
            if (cycles > 0) {
                cpu.addCycles(cycles);
            }
        }
    }

    private boolean isContended(int location) {
        return mappedMemory == null ? profile.isContendedMemoryAddress(location) : mappedMemory.isContended(location);
    }

    private void registerDevice(int lowPort, DeviceContext<Integer, Integer> device) {
        DeviceContext<Integer, Integer> old = attachedDevices.get(lowPort);
        if (old != null) {
            throw portConflict(lowPort, device, old);
        }
        attachedDevices.set(lowPort, device);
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
        frameCycles = (frameCycles + tstates) % displayFrameTstates;
    }

    /**
     * Handles all I/O accesses whose low address byte matches {@code lowPort}.
     * <p>
     * The CPU API exposes one device slot per low byte, so this bus installs one dispatcher for each value from
     * {@code 0x00} to {@code 0xFF}. The dispatcher still receives the original 16-bit {@code portAddress}, applies
     * the Spectrum contention rules for that full address, and forwards it to every responding device.
     * Unclaimed reads use the floating bus.
     */
    private class PortDispatcher implements DeviceContext<Integer, Integer> {
        @Override public Class<Integer> getReadType() { return Integer.class; }
        @Override public Class<Integer> getWriteType() { return Integer.class; }

        // Floating-bus reads observe the ULA value on the last T-state of the 4T I/O read cycle.
        // By the time readIO() reaches this bus dispatcher, frameCycles already points at the start of that cycle,
        // so sampling the ULA fetch position requires a +3 T-state offset.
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
            if (driven) {
                return data;
            }
            // applyPortContention() advances frameCycles through cpu.addCycles(), so sample from
            // the already-delayed clock position instead of adding the same wait states twice.
            long sampleCycle = (frameCycles + IO_READ_SAMPLE_OFFSET) % displayFrameTstates;
            return readFloatingBus(sampleCycle) & 0xFF;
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
            int cycles = profile.portContentionDelay(frameCycles, portAddress, isContended(portAddress));
            if (cycles > 0) {
                cpu.addCycles(cycles);
            }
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

        /**
         * Reads the ZX Spectrum floating-bus value for a given frame-relative sample cycle.
         * <p>
         * During active ULA fetch phases, this returns the screen or attribute byte currently driven by the ULA.
         * Outside the visible fetch window, the bus is treated as undriven and this returns {@code 0xFF}.
         *
         * @param sampleCycle frame-relative cycle at which IN contention samples the floating bus
         * @return value observed on the floating bus at {@code sampleCycle}, or {@code 0xFF} when no ULA fetch is active
         */
        private byte readFloatingBus(long sampleCycle) {
            long visibleCycles = sampleCycle - firstFloatingBusTstate;
            if (visibleCycles < 0) {
                return (byte) profile.undrivenBusDataByte;
            }

            int line = (int) (visibleCycles / displayLineTstates);
            if (line < 0 || line >= profile.screenHeightPixels) {
                return (byte) profile.undrivenBusDataByte;
            }

            int cycleInLine = (int) (visibleCycles % displayLineTstates);
            if (!profile.isFloatingBusDrivenAtCycle(cycleInLine)) {
                return (byte) profile.undrivenBusDataByte;
            }

            int column = profile.floatingBusColumnAt(cycleInLine);
            int floatingBusAddress = profile.isFloatingBusAttributePhase(cycleInLine)
                    ? profile.attributeAddressAt(line, column)
                    : profile.screenAddressAt(line, column);

            return mappedMemory == null ? memory.read(floatingBusAddress) : mappedMemory.readScreen(floatingBusAddress);
        }
    }
}
