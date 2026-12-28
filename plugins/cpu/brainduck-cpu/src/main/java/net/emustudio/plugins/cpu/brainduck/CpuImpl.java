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
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * CPU of BrainDuck, which runs brainfuck programs.
 * <p>
 * The program is in memory, one instruction per byte, and it ends with 0 (halt). The data pointer P starts at the address
 * after the program, and the data are cleared at reset. Instructions:
 * <ul>
 *     <li>0 halt</li>
 *     <li>1 {@code >}: P = P + 1</li>
 *     <li>2 {@code <}: P = P - 1</li>
 *     <li>3 {@code +}: (P) = (P) + 1</li>
 *     <li>4 {@code -}: (P) = (P) - 1</li>
 *     <li>5 {@code .}: print (P)</li>
 *     <li>6 {@code ,}: read (P)</li>
 *     <li>7 {@code [}: if (P) is 0, jump after the matching {@code ]}</li>
 *     <li>8 {@code ]}: if (P) is not 0, jump after the matching {@code [}</li>
 * </ul>
 * Input and output go to a {@link DeviceContext} of bytes, usually a terminal, connected to the CPU. Writing to its address
 * {@value #DATA_ADDRESS} prints a byte, and reading it returns one. Reading the address {@value #STATUS_ADDRESS} returns
 * the status of the input: the bit {@value #STATUS_READY} means that a byte is ready, the bit {@value #STATUS_ENDED} that
 * the input ended. Then {@code ,} stores 0. If neither is set, the instruction waits for the input. A device which cannot be
 * read at the status address is always ready.
 * <p>
 * When the CPU runs, it executes simple loops and repeated instructions at once, directly in the memory cells. When it
 * steps, or when emuStudio records instructions, it executes them one by one through the memory context.
 */
@ThreadSafe
public class CpuImpl extends AbstractCPU {
    static final byte HALT = 0;
    static final byte NEXT = 1;
    static final byte PREVIOUS = 2;
    static final byte INCREMENT = 3;
    static final byte DECREMENT = 4;
    static final byte PRINT = 5;
    static final byte READ = 6;
    static final byte LOOP_START = 7;
    static final byte LOOP_END = 8;

    static final int DATA_ADDRESS = 0;
    static final int STATUS_ADDRESS = 1;
    static final int STATUS_READY = 1;
    static final int STATUS_ENDED = 2;
    static final String IO_SOURCE = "terminal";

    private static final int ADDRESS_SPACE_SIZE = 0x10000;
    private static final long CYCLES_BATCH = 1 << 16;
    private static final long NOTIFY_PERIOD_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
    private static final long INPUT_POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(1);
    private static final long STEP_INPUT_WAIT_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

    // Written only by the emulation thread, or while the CPU is not running; symbols read them from any thread
    private volatile int ip;
    private volatile int p;
    private volatile int codeEnd;
    private volatile Profile profile = Profile.EMPTY;
    private volatile boolean profileChanged;

    private final MemoryListener codeListener = this::memoryChanged;
    private final AnnotationListener breakpointListener = new BreakpointListener();

    private ByteMemoryContext memory;
    private DeviceContext<Byte> terminal;
    private boolean canRead;
    private boolean canWrite;
    private boolean hasStatus = true;
    private volatile Decoder decoder;

    public CpuImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CPUContext.class, new Context());
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        memory = applicationApi.getContextPool().getOrThrow(ByteMemoryContext.class);
        Optional<DeviceContext> device = applicationApi.getContextPool().get(DeviceContext.class);
        if (device.isPresent()) {
            if (device.get().getDataType() != Byte.class) {
                throw new PluginInitializationException("The device connected to the CPU must work with bytes, but it uses "
                        + device.get().getDataType().getName());
            }
            terminal = device.get();
            canRead = terminal.canRead();
            canWrite = terminal.canWrite();
        }
        decoder = new DecoderImpl(memory);
        memory.addMemoryListener(codeListener);
        applicationApi.getAnnotations().addListener(breakpointListener);

        Debugging debugging = applicationApi.getDebugging();
        debugging.register(Symbol.value("p", "Data pointer (P)", ValueType.number(16), () -> p));
        debugging.register(Symbol.function("level", "Number of loops around the instruction at the address",
                ValueType.number(16), List.of(ValueType.number(16)), arguments -> getLoopLevel((int) arguments.number(0))));

        debugging.clearDebugColumns();
        for (Map.Entry<String, String> column : Debugging.DEFAULT_DEBUG_COLUMNS) {
            debugging.addDebugColumn(column.getKey(), column.getValue());
            if (column.getKey().equals("Instruction")) {
                debugging.addDebugColumn("Loop level", "dec(level(addr))");
            }
        }

        debugging.addStatusEntry("Registers", "IP", "hex(pc, 16)");
        debugging.addStatusEntry("Registers", "P", "hex(p, 16)");
        debugging.addStatusEntry("Registers", "(P)", "hex(mem(p), 8)");
        debugging.addStatusEntry("Registers", "Loop level", "dec(level(pc))");
        debugging.addStatusEntry("CPU", "State", "state");
        debugging.addStatusEntry("CPU", "Frequency", "freq");
        debugging.addStatusEntry("CPU", "Next", "instr(pc)");
    }

    @Override
    protected RunState stepInternal() {
        Profile current = currentProfile();
        int address = ip;
        int pointer = p;
        byte instruction = memory.read(address);
        switch (instruction) {
            case HALT:
                ip = address + 1;
                addCycles(1);
                return RunState.STATE_STOPPED_NORMAL;
            case NEXT:
                if (pointer + 1 >= memory.getSize()) {
                    return RunState.STATE_STOPPED_ADDR_FALLOUT;
                }
                p = pointer + 1;
                break;
            case PREVIOUS:
                if (pointer == 0) {
                    return RunState.STATE_STOPPED_ADDR_FALLOUT;
                }
                p = pointer - 1;
                break;
            case INCREMENT:
                memory.write(pointer, (byte) (memory.read(pointer) + 1));
                break;
            case DECREMENT:
                memory.write(pointer, (byte) (memory.read(pointer) - 1));
                break;
            case PRINT:
                byte output = memory.read(pointer);
                print(output);
                reportOutput(IO_SOURCE, DATA_ADDRESS, output);
                break;
            case READ:
                int status = waitForInput(STEP_INPUT_WAIT_NANOS);
                if (isWaiting(status)) {
                    return RunState.STATE_RUNNING;
                }
                byte input = read(status);
                reportInput(IO_SOURCE, DATA_ADDRESS, input);
                memory.write(pointer, input);
                break;
            case LOOP_START:
            case LOOP_END:
                boolean start = instruction == LOOP_START;
                if ((memory.read(pointer) == 0) == start) {
                    int target = findJump(current, address, start);
                    if (target == Profile.NO_MATCH) {
                        return RunState.STATE_STOPPED_BAD_INSTR;
                    }
                    ip = target;
                    addCycles(1);
                    return RunState.STATE_RUNNING;
                }
                break;
            default:
                return RunState.STATE_STOPPED_BAD_INSTR;
        }
        ip = address + 1;
        addCycles(1);
        return RunState.STATE_RUNNING;
    }

    @Override
    protected RunState runInternal() throws Exception {
        if (!canAccessCells()) {
            return super.runInternal();
        }
        byte[] cells = memory.getRawBank(0);
        int size = cells.length;
        Profile current = currentProfile();
        int end = current.end;
        int address = ip;
        int pointer = p;
        long cycles = 0;
        int changedFrom = Integer.MAX_VALUE;
        int changedTo = -1;
        long lastNotification = System.nanoTime();
        boolean codeChanged = false;
        RunState state = RunState.STATE_RUNNING;
        try {
            do {
                if (address >= end) {
                    state = stepSlowly(address, pointer);
                    address = ip;
                    pointer = p;
                    current = currentProfile();
                    end = current.end;
                    continue;
                }
                byte instruction = cells[address];
                switch (instruction) {
                    case HALT:
                        address++;
                        cycles++;
                        state = RunState.STATE_STOPPED_NORMAL;
                        break;
                    case NEXT:
                    case PREVIOUS:
                        int count = (current.kind(address) == Profile.REPEAT) ? current.count(address) : 1;
                        int moved = pointer + ((instruction == NEXT) ? count : -count);
                        if (moved < 0 || moved >= size) {
                            // Near the end of memory, the instructions are executed one by one
                            count = 1;
                            moved = pointer + ((instruction == NEXT) ? 1 : -1);
                            if (moved < 0 || moved >= size) {
                                state = RunState.STATE_STOPPED_ADDR_FALLOUT;
                                break;
                            }
                        }
                        pointer = moved;
                        address += count;
                        cycles += count;
                        break;
                    case INCREMENT:
                    case DECREMENT:
                        // A program which changes itself is executed one instruction at a time
                        count = (current.kind(address) == Profile.REPEAT && pointer >= end) ? current.count(address) : 1;
                        cells[pointer] += (byte) ((instruction == INCREMENT) ? count : -count);
                        changedFrom = Math.min(changedFrom, pointer);
                        changedTo = Math.max(changedTo, pointer);
                        address += count;
                        cycles += count;
                        codeChanged |= pointer < end;
                        break;
                    case PRINT:
                        count = (current.kind(address) == Profile.REPEAT) ? current.count(address) : 1;
                        for (int i = 0; i < count; i++) {
                            print(cells[pointer]);
                        }
                        address += count;
                        cycles += count;
                        break;
                    case READ:
                        int status = inputStatus();
                        if (isWaiting(status)) {
                            addCycles(cycles);
                            cycles = 0;
                            if (changedTo >= 0) {
                                memory.notifyRawChange(changedFrom, changedTo);
                                changedFrom = Integer.MAX_VALUE;
                                changedTo = -1;
                            }
                            status = waitForInputWhileRunning(address);
                            if (isWaiting(status)) {
                                return state;
                            }
                        }
                        cells[pointer] = read(status);
                        changedFrom = Math.min(changedFrom, pointer);
                        changedTo = Math.max(changedTo, pointer);
                        address++;
                        cycles++;
                        codeChanged |= pointer < end;
                        break;
                    case LOOP_START:
                        byte kind = current.kind(address);
                        if (cells[pointer] == 0) {
                            int target = current.jump(address);
                            if (target == Profile.NO_MATCH) {
                                state = RunState.STATE_STOPPED_BAD_INSTR;
                                break;
                            }
                            address = target;
                            cycles++;
                        } else if (kind == Profile.SCAN) {
                            Profile.Loop loop = current.loop(address);
                            int iterations = 0;
                            while (cells[pointer] != 0 && pointer + loop.minOffset >= 0 && pointer + loop.maxOffset < size) {
                                pointer += loop.step;
                                iterations++;
                            }
                            // Near the end of memory, the instructions are executed one by one
                            address = (cells[pointer] == 0) ? current.jump(address) : address + 1;
                            cycles += loop.cycles(iterations);
                        } else if (kind == Profile.COPY) {
                            Profile.Loop loop = current.loop(address);
                            int from = pointer + loop.minOffset;
                            int to = pointer + loop.maxOffset;
                            if (from < end || to >= size) {
                                // The loop changes the program, or it is near the end of memory; it is executed slowly
                                address++;
                                cycles++;
                                break;
                            }
                            int value = cells[pointer] & 0xFF;
                            for (int target = 0; target < loop.targets(); target++) {
                                cells[pointer + loop.offset(target)] += (byte) (value * loop.factor(target));
                            }
                            cells[pointer] = 0;
                            changedFrom = Math.min(changedFrom, from);
                            changedTo = Math.max(changedTo, to);
                            address = current.jump(address);
                            cycles += loop.cycles(value);
                        } else {
                            address++;
                            cycles++;
                        }
                        break;
                    case LOOP_END:
                        if (cells[pointer] != 0) {
                            int target = current.jump(address);
                            if (target == Profile.NO_MATCH) {
                                state = RunState.STATE_STOPPED_BAD_INSTR;
                                break;
                            }
                            address = target;
                        } else {
                            address++;
                        }
                        cycles++;
                        break;
                    default:
                        state = RunState.STATE_STOPPED_BAD_INSTR;
                        break;
                }
                if (cycles >= CYCLES_BATCH || codeChanged) {
                    addCycles(cycles);
                    cycles = 0;
                    long now = System.nanoTime();
                    if (changedTo >= 0 && (codeChanged || now - lastNotification >= NOTIFY_PERIOD_NANOS)) {
                        memory.notifyRawChange(changedFrom, changedTo);
                        changedFrom = Integer.MAX_VALUE;
                        changedTo = -1;
                        lastNotification = now;
                    }
                    if (codeChanged) {
                        codeChanged = false;
                        profileChanged = true;
                    }
                    current = currentProfile();
                    end = current.end;
                }
            } while (state == RunState.STATE_RUNNING && canContinue(address));
        } finally {
            ip = address;
            p = pointer;
            addCycles(cycles);
            if (changedTo >= 0) {
                memory.notifyRawChange(changedFrom, changedTo);
            }
        }
        return state;
    }

    @Override
    protected void resetInternal(int address) {
        ip = address;
        int size = memory.getSize();
        int end = address;
        while (end < size && memory.peek(end) != HALT) {
            end++;
        }
        if (end < size - 1) {
            codeEnd = end + 1;
            p = end + 1;
            Byte[] zeros = new Byte[size - codeEnd];
            Arrays.fill(zeros, (byte) 0);
            memory.write(codeEnd, zeros);
        } else {
            codeEnd = Math.min(end + 1, size);
            p = 0;
        }
        profileChanged = true;
        currentProfile();
    }

    @Override
    protected int getInstructionLocation() {
        return ip;
    }

    @Override
    protected void setInstructionLocationInternal(int address) {
        ip = address;
    }

    @Override
    public int getAddressSpaceSize() {
        return ADDRESS_SPACE_SIZE;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void destroy() {
        applicationApi.getAnnotations().removeListener(breakpointListener);
        if (memory != null) {
            memory.removeMemoryListener(codeListener);
        }
    }

    int getP() {
        return p;
    }

    int getLoopLevel(int address) {
        Profile current = profile;
        return (address >= 0 && address < current.end) ? current.level(address) : 0;
    }

    private RunState stepSlowly(int address, int pointer) {
        ip = address;
        p = pointer;
        return stepInternal();
    }

    private boolean canAccessCells() {
        return (memory.getSelectedBank() == 0 || memory.getCommonBoundary() == 0) && memory.getReadOnlyRanges().isEmpty();
    }

    private Profile currentProfile() {
        if (profileChanged) {
            profileChanged = false;
            int end = codeEnd;
            byte[] code = new byte[end];
            boolean[] breakpoints = new boolean[end];
            Annotations annotations = applicationApi.getAnnotations();
            for (int address = 0; address < end; address++) {
                code[address] = memory.peek(address);
                breakpoints[address] = annotations.contains(address, Annotations.Kind.BREAKPOINT);
            }
            profile = Profile.build(code, breakpoints);
        }
        return profile;
    }

    private int findJump(Profile current, int address, boolean forward) {
        if (address < current.end) {
            return current.jump(address);
        }
        int size = memory.getSize();
        int level = 0;
        for (int i = forward ? address + 1 : address - 1; i >= 0 && i < size; i += forward ? 1 : -1) {
            byte instruction = memory.peek(i);
            if (instruction == HALT) {
                break;
            } else if (instruction == (forward ? LOOP_END : LOOP_START)) {
                if (level == 0) {
                    return i + 1;
                }
                level--;
            } else if (instruction == (forward ? LOOP_START : LOOP_END)) {
                level++;
            }
        }
        return Profile.NO_MATCH;
    }

    private void memoryChanged(int from, int to) {
        if (from < codeEnd) {
            profileChanged = true;
        }
    }

    private void print(byte value) {
        if (canWrite) {
            terminal.write(DATA_ADDRESS, value);
        }
    }

    private int inputStatus() {
        if (!canRead) {
            return STATUS_ENDED;
        }
        if (hasStatus) {
            try {
                return terminal.read(STATUS_ADDRESS);
            } catch (IllegalArgumentException e) {
                hasStatus = false;
            }
        }
        return STATUS_READY;
    }

    private static boolean isWaiting(int status) {
        return (status & (STATUS_READY | STATUS_ENDED)) == 0;
    }

    private byte read(int status) {
        return ((status & STATUS_READY) != 0) ? terminal.read(DATA_ADDRESS) : 0;
    }

    /**
     * Waits for the input during a step, but not too long, so that the CPU can be paused.
     */
    private int waitForInput(long nanos) {
        long deadline = System.nanoTime() + nanos;
        int status = inputStatus();
        while (isWaiting(status) && System.nanoTime() < deadline && !Thread.currentThread().isInterrupted()) {
            LockSupport.parkNanos(INPUT_POLL_NANOS);
            status = inputStatus();
        }
        return status;
    }

    /**
     * Waits for the input during a run, until the CPU is paused. A breakpoint at the instruction stops it too, because
     * {@link #canContinue(int)} cannot tell it from the pause.
     */
    private int waitForInputWhileRunning(int address) {
        int status = inputStatus();
        while (isWaiting(status) && canContinue(address)) {
            LockSupport.parkNanos(INPUT_POLL_NANOS);
            status = inputStatus();
        }
        return status;
    }

    private final class BreakpointListener implements AnnotationListener {

        @Override
        public void added(Annotation annotation) {
            changed(annotation);
        }

        @Override
        public void removed(Annotation annotation) {
            changed(annotation);
        }

        private void changed(Annotation annotation) {
            if (annotation.getKind() == Annotations.Kind.BREAKPOINT && annotation.getStart() < codeEnd) {
                profileChanged = true;
            }
        }
    }

    private final class Context extends AbstractCPUContext {
        Context() {
            super(CpuImpl.this);
        }

        @Override
        public boolean isPassedCyclesSupported() {
            return true;
        }

        @Override
        public Decoder getDecoder() {
            Decoder current = decoder;
            if (current == null) {
                throw new IllegalStateException("The CPU is not initialized");
            }
            return current;
        }
    }
}
