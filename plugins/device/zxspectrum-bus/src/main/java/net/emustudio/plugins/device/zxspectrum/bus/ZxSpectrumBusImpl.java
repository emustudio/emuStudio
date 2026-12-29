/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.device.zxspectrum.bus.api.JoystickKeys;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.PortDevice;
import net.emustudio.plugins.device.zxspectrum.bus.api.RomOverlay;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Bus of the ZX Spectrum.
 * <p>
 * The CPU reports cycles after each instruction, but the ULA has to know when exactly the memory and ports are accessed.
 * Therefore the bus counts the cycles of each access itself, and after the instruction it adds the rest of its cycles.
 * Fields with cycles are used only by the emulation thread.
 */
@ThreadSafe
final class ZxSpectrumBusImpl extends AbstractMemoryContext<Byte> implements ZxSpectrumBus {
    private static final int PORTS = 256;
    private static final int SCREEN_COLUMNS = ModelProfile.SCREEN_WIDTH / 8;
    private static final int OPCODE_FETCH_CYCLES = 4;
    private static final int MEMORY_CYCLES = 3;
    private static final int PORT_CYCLES = 4;
    private static final int PORT_SAMPLE_CYCLES = 3;
    private static final int IDLE_BUS = 0xFF;
    private static final int NO_CELL = -1;

    private final ModelProfile profile;
    private final int screenDelay;
    private final List<List<DeviceContext<Byte>>> devices = new ArrayList<>(PORTS);
    private final List<PassedCyclesListener> cyclesListeners = new CopyOnWriteArrayList<>();
    private final List<CPUListener> cpuListeners = new CopyOnWriteArrayList<>();
    private final DeviceContext<Byte> tapeEar = new TapeEar();
    private final DeviceContext<Byte> cpuPorts = new CpuPorts();
    private final PassedCyclesListener cyclesListener = this::cpuCyclesPassed;
    private final MemoryListener memoryListener = this::memoryChanged;
    private final InternalCyclesListener cpuInternalCyclesListener = new InternalCyclesListener() {
        @Override
        public void internalCycles(int address, int cycles) {
            cpuInternalCycles(address, cycles);
        }

        @Override
        public void refreshed(int address) {
            cpuRefreshed(address);
        }
    };
    private final CPUListener cpuListener = new CPUListener() {
        @Override
        public void runStateChanged(CPU.RunState state) {
            cpuListeners.forEach(listener -> listener.runStateChanged(state));
        }

        @Override
        public void internalStateChanged() {
            cpuListeners.forEach(CPUListener::internalStateChanged);
        }
    };

    private volatile ContextZ80 cpu;
    private volatile MemoryContext<Byte> backingMemory;
    private volatile SpectrumMemory memory;
    private volatile int attachedPorts;
    private volatile int kempston;
    private volatile InternalCyclesListener internalCyclesListener; // can be null
    private volatile RomOverlay romOverlay; // can be null
    private volatile JoystickKeys joystickKeys; // can be null
    private volatile Boolean tapeLevel; // null if no tape player drives the input

    private int frameCycle;
    private int countedCycles; // cycles of the current instruction which were counted already
    private boolean opcodeFetch = true;
    private boolean indexPrefix; // the previous opcode was DD or FD
    private boolean addingWaitStates;
    // Cells disturbed by the last refreshes, one for even and one for odd pairs of columns. The beam comes to a cell up to
    // 9 cycles after the refresh, and the next pair can be disturbed before that.
    private final int[] snowCells = {NO_CELL, NO_CELL};
    private final int[] snowRefreshes = new int[2];

    ZxSpectrumBusImpl(ModelProfile profile, boolean lateTiming) {
        this.profile = Objects.requireNonNull(profile);
        this.screenDelay = lateTiming ? 1 : 0;
        for (int port = 0; port < PORTS; port++) {
            devices.add(new CopyOnWriteArrayList<>());
        }
    }

    void initialize(ContextZ80 cpu, MemoryContext<Byte> memory, List<byte[]> roms)
            throws PluginInitializationException {
        if (!cpu.isPassedCyclesSupported()) {
            throw new PluginInitializationException("The CPU must count cycles");
        }
        this.memory = new SpectrumMemory(profile, memory, roms);
        this.cpu = cpu;
        while (attachedPorts < PORTS) {
            if (!cpu.attachDevice(attachedPorts, cpuPorts)) {
                throw new PluginInitializationException("Port " + Numbers.formatHex(attachedPorts, 8)
                        + " of the CPU is used by another device; connect it to the bus");
            }
            attachedPorts++;
        }
        backingMemory = memory;
        memory.addMemoryListener(memoryListener);
        cpu.addCPUListener(cpuListener);
        cpu.addPassedCyclesListener(cyclesListener);
        cpu.setInternalCyclesListener(cpuInternalCyclesListener);
    }

    void reset() {
        frameCycle = 0;
        countedCycles = 0;
        opcodeFetch = true;
        indexPrefix = false;
        Arrays.fill(snowCells, NO_CELL);
        RomOverlay overlay = romOverlay;
        if (overlay != null) {
            overlay.reset();
        }
        SpectrumMemory current = memory;
        if (current != null) {
            current.reset();
            notifyMemoryChanged(0, SpectrumMemory.SIZE - 1);
        }
    }

    void destroy() {
        ContextZ80 currentCpu = cpu;
        if (currentCpu != null) {
            while (attachedPorts > 0) {
                currentCpu.detachDevice(--attachedPorts);
            }
            currentCpu.removeCPUListener(cpuListener);
            currentCpu.removePassedCyclesListener(cyclesListener);
            currentCpu.setInternalCyclesListener(null);
        }
        MemoryContext<Byte> currentMemory = backingMemory;
        if (currentMemory != null) {
            currentMemory.removeMemoryListener(memoryListener);
        }
    }

    DeviceContext<Byte> getTapeEar() {
        return tapeEar;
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

    // Memory

    @Override
    public Class<Byte> getCellType() {
        return Byte.class;
    }

    @Override
    public Byte peek(int address) {
        Objects.checkIndex(address, SpectrumMemory.SIZE);
        RomOverlay overlay = romOverlay;
        return isOverlaid(overlay, address) ? overlay.read(address) : memory.read(address);
    }

    private static boolean isOverlaid(RomOverlay overlay, int address) {
        return overlay != null && address < RomOverlay.SIZE && overlay.isActive();
    }

    @Override
    public void setRomOverlay(RomOverlay overlay) {
        romOverlay = overlay;
        notifyMemoryChanged(0, RomOverlay.SIZE - 1);
    }

    @Override
    public boolean isRomOverlaid() {
        return isOverlaid(romOverlay, 0);
    }

    @Override
    public boolean isPagingLocked() {
        return memory.isPagingLocked();
    }

    @Override
    public byte readScreenMemory(int address) {
        return memory.readScreen(address);
    }

    @Override
    public int fetchScreen(int y, int column) {
        int pair = (column >>> 1) & 1;
        int source = column;
        if (snowCells[pair] == y * SCREEN_COLUMNS + column) {
            snowCells[pair] = NO_CELL;
            if ((column & 1) == 0) {
                int refresh = snowRefreshes[pair];
                return (memory.readSnow(ModelProfile.bitmapAddress(y, column), refresh) & 0xFF) << 8
                        | memory.readSnow(ModelProfile.attributeAddress(y, column), refresh) & 0xFF;
            }
            source = column - 1;
        }
        return (readScreenMemory(ModelProfile.bitmapAddress(y, source)) & 0xFF) << 8
                | readScreenMemory(ModelProfile.attributeAddress(y, source)) & 0xFF;
    }

    /**
     * Reads a cell for the CPU.
     */
    @Override
    public Byte read(int address) {
        waitForMemory(address);
        if (opcodeFetch) {
            switchRomOverlay(address);
        }
        byte value = peek(address);
        if (opcodeFetch) {
            opcodeFetched(value & 0xFF);
            count(OPCODE_FETCH_CYCLES);
        } else {
            count(MEMORY_CYCLES);
        }
        return value;
    }

    private void switchRomOverlay(int address) {
        RomOverlay overlay = romOverlay;
        if (overlay != null) {
            boolean active = overlay.isActive();
            overlay.opcodeFetch(address, memory.isBasicRomSelected());
            if (active != overlay.isActive()) {
                notifyMemoryChanged(0, RomOverlay.SIZE - 1);
            }
        }
    }

    /**
     * Writes a cell for the CPU.
     */
    @Override
    public void write(int address, Byte value) {
        waitForMemory(address);
        writeCell(address, value);
        opcodeFetch = false;
        count(MEMORY_CYCLES);
    }

    /**
     * Reads cells. The CPU does not use it, so it takes no time.
     */
    @Override
    public Byte[] read(int address, int count) {
        Objects.checkFromIndexSize(address, count, SpectrumMemory.SIZE);
        Byte[] values = new Byte[count];
        for (int i = 0; i < count; i++) {
            values[i] = peek(address + i);
        }
        return values;
    }

    /**
     * Writes cells. The CPU does not use it, so it takes no time.
     */
    @Override
    public void write(int address, Byte[] values) {
        Objects.checkFromIndexSize(address, values.length, SpectrumMemory.SIZE);
        for (int i = 0; i < values.length; i++) {
            writeCell(address + i, values[i]);
        }
    }

    private void writeCell(int address, byte value) {
        Objects.checkIndex(address, SpectrumMemory.SIZE);
        if (!isOverlaid(romOverlay, address) && memory.write(address, value)) {
            notifyMemoryChanged(address, address);
        }
    }

    private void memoryChanged(int from, int to) {
        if (memory.isLarge()) { // the changed cells can be anywhere, or nowhere
            notifyMemoryChanged(0, SpectrumMemory.SIZE - 1);
        } else {
            notifyMemoryChanged(from, to);
        }
    }

    // Time

    /**
     * Finds out if another opcode fetch follows. After DD CB and FD CB, the CPU reads the rest as data.
     */
    private void opcodeFetched(int opcode) {
        boolean afterIndexPrefix = indexPrefix;
        indexPrefix = opcode == 0xDD || opcode == 0xFD;
        opcodeFetch = indexPrefix || opcode == 0xED || opcode == 0xCB && !afterIndexPrefix;
    }

    private void waitForMemory(int address) {
        if (memory.isContended(address)) {
            addWaitStates(profile.getContention(getScreenCycle()));
        }
    }

    /**
     * Counts cycles of the current instruction before the CPU reports them.
     */
    private void count(int cycles) {
        countedCycles += cycles;
        advance(cycles);
    }

    /**
     * Counts cycles without a read or write. The ULA sees only the address, so it can stop the CPU in each of them.
     */
    private void cpuInternalCycles(int address, int cycles) {
        if (memory.isContended(address)) {
            for (int i = 0; i < cycles; i++) {
                addWaitStates(profile.getInternalContention(getScreenCycle()));
                count(1);
            }
        } else {
            count(cycles);
        }
        InternalCyclesListener listener = internalCyclesListener;
        if (listener != null) {
            listener.internalCycles(address, cycles);
        }
    }

    private void cpuRefreshed(int address) {
        if (profile.hasSnow() && memory.isContended(address)) {
            int cell = profile.getSnowCell(getScreenCycle());
            if (cell != NO_CELL) {
                int pair = (cell >>> 1) & 1;
                snowCells[pair] = cell;
                snowRefreshes[pair] = address;
            }
        }
        InternalCyclesListener listener = internalCyclesListener;
        if (listener != null) {
            listener.refreshed(address);
        }
    }

    private void cpuCyclesPassed(long cycles) {
        if (addingWaitStates) {
            advance(cycles);
            return;
        }
        long rest = cycles - countedCycles;
        opcodeFetch = true;
        indexPrefix = false;
        countedCycles = (int) Math.max(0, -rest);
        if (rest > 0) {
            advance(rest);
        }
    }

    private void advance(long cycles) {
        frameCycle = (int) ((frameCycle + cycles) % profile.frameTstates);
        for (PassedCyclesListener listener : cyclesListeners) {
            listener.passedCycles(cycles);
        }
    }

    @Override
    public void addWaitStates(int cycles) {
        if (cycles > 0) {
            addingWaitStates = true;
            try {
                cpu.addWaitStates(cycles);
            } finally {
                addingWaitStates = false;
            }
        }
    }

    @Override
    public void setInternalCyclesListener(InternalCyclesListener listener) {
        internalCyclesListener = listener;
    }

    @Override
    public void addPassedCyclesListener(PassedCyclesListener listener) {
        cyclesListeners.add(Objects.requireNonNull(listener));
    }

    @Override
    public void removePassedCyclesListener(PassedCyclesListener listener) {
        cyclesListeners.remove(listener);
    }

    // Ports

    @Override
    public boolean attachDevice(int port, DeviceContext<Byte> device) {
        Objects.requireNonNull(device);
        List<DeviceContext<Byte>> attached = devices.get(port);
        if (!attached.contains(device)) {
            attached.add(device);
        }
        return true;
    }

    @Override
    public void detachDevice(int port) {
        devices.get(port).clear();
    }

    @Override
    public void detachDevice(int port, DeviceContext<Byte> device) {
        devices.get(port).remove(device);
    }

    @Override
    public void setJoystickInput(int joystick, int directions) {
        if (profile.joystick == ModelProfile.Joystick.GAMA) {
            SpectrumMemory current = memory;
            if (current != null) {
                current.setGamaJoystick(joystick, directions);
            }
        } else {
            kempston = Math.max(0, directions);
        }
    }

    @Override
    public void setJoystickKeys(JoystickKeys keys) {
        joystickKeys = keys;
    }

    @Override
    public JoystickKeys getJoystickKeys() {
        return joystickKeys;
    }

    private boolean isKempstonPort(int port) {
        switch (profile.paging) {
            case TIMEX:
                return (port & 0x20) == 0;
            case PENTAGON:
                return (port & 0xFF) == 0x1F && !isRomOverlaid();
            default:
                return false;
        }
    }

    private int readPort(int port) {
        int value = memory.readPort(port);
        if (value >= 0) {
            return value;
        }
        value = IDLE_BUS;
        boolean driven = false;
        for (DeviceContext<Byte> device : devices.get(port & 0xFF)) {
            if (canRead(device, port)) {
                value &= device.read(port);
                driven = true;
            }
        }
        if (isKempstonPort(port)) {
            return driven ? value | kempston : kempston; // another joystick can be connected, too
        }
        if (driven) {
            return value;
        }
        int address = profile.getFloatingBusAddress(getScreenCycle());
        return address < 0 ? IDLE_BUS : readScreenMemory(address);
    }

    private static boolean canRead(DeviceContext<Byte> device, int port) {
        return device.canRead() && (!(device instanceof PortDevice) || ((PortDevice) device).canRead(port));
    }

    private static boolean canWrite(DeviceContext<Byte> device, int port) {
        return device.canWrite() && (!(device instanceof PortDevice) || ((PortDevice) device).canWrite(port));
    }

    private void writePort(int port, byte value) {
        writePaging(port, value);
        for (DeviceContext<Byte> device : devices.get(port & 0xFF)) {
            if (canWrite(device, port)) {
                device.write(port, value);
            }
        }
    }

    private void writePaging(int port, byte value) {
        if (memory.writePort(port, value & 0xFF)) {
            notifyMemoryChanged(0, SpectrumMemory.SIZE - 1);
        }
    }

    // Tape

    @Override
    public boolean isTapeEarHigh() {
        return Boolean.TRUE.equals(tapeLevel);
    }

    @Override
    public boolean isTapeEarDriven() {
        return tapeLevel != null;
    }

    @Override
    public void releaseTapeEarLine() {
        tapeLevel = null;
    }

    // CPU

    @Override
    public void signalInterrupt(byte[] data) {
        cpu.signalInterrupt(data);
    }

    @Override
    public void cancelInterrupt() {
        cpu.cancelInterrupt();
    }

    @Override
    public void signalNonMaskableInterrupt() {
        cpu.signalNonMaskableInterrupt();
    }

    @Override
    public CPU.RunState getRunState() {
        return cpu.getRunState();
    }

    @Override
    public int getInstructionLocation() {
        return cpu.getInstructionLocation();
    }

    @Override
    public Decoder getDecoder() {
        return cpu.getDecoder();
    }

    @Override
    public double getTargetFrequencyKHz() {
        return cpu.getTargetFrequencyKHz();
    }

    @Override
    public void setTargetFrequencyKHz(double kHz) {
        cpu.setTargetFrequencyKHz(kHz);
    }

    @Override
    public double getMeasuredFrequencyKHz() {
        return cpu.getMeasuredFrequencyKHz();
    }

    @Override
    public boolean isPassedCyclesSupported() {
        return true;
    }

    @Override
    public void addCPUListener(CPUListener listener) {
        cpuListeners.add(Objects.requireNonNull(listener));
    }

    @Override
    public void removeCPUListener(CPUListener listener) {
        cpuListeners.remove(listener);
    }

    /**
     * Device which the CPU sees on all its ports.
     */
    private final class CpuPorts implements DeviceContext<Byte> {
        @Override
        public Class<Byte> getDataType() {
            return Byte.class;
        }

        @Override
        public boolean canRead() {
            return true;
        }

        @Override
        public boolean canWrite() {
            return true;
        }

        @Override
        public Byte read(int port) {
            waitForPort(port);
            count(PORT_SAMPLE_CYCLES);
            byte value = (byte) readPort(port);
            if (profile.paging == ModelProfile.Paging.SPECTRUM_128) {
                writePaging(port, value); // the paging hardware does not know if the CPU reads or writes
            }
            count(PORT_CYCLES - PORT_SAMPLE_CYCLES);
            return value;
        }

        @Override
        public void write(int port, Byte value) {
            waitForPort(port);
            writePort(port, value);
            count(PORT_CYCLES);
        }

        private void waitForPort(int port) {
            addWaitStates(profile.getPortContention(getScreenCycle(), port, memory.isContended(port)));
        }
    }

    /**
     * Tape input. Bit 0 is its level.
     */
    private final class TapeEar implements DeviceContext<Byte> {
        @Override
        public Class<Byte> getDataType() {
            return Byte.class;
        }

        @Override
        public boolean canRead() {
            return true;
        }

        @Override
        public boolean canWrite() {
            return true;
        }

        @Override
        public Byte read(int address) {
            return (byte) (isTapeEarHigh() ? 1 : 0);
        }

        @Override
        public void write(int address, Byte value) {
            tapeLevel = (value & 1) != 0;
        }
    }
}
