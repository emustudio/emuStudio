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
package net.emustudio.application.recording;

import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.plugin.cpu.*;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Records executed instructions into a recording. It is set to the CPU only while recording.
 * <p>
 * The CPU calls it on the emulation thread. Memory changes from other threads, for example edits by the user, are
 * ignored. Registers which change between recorded instructions, for example when the user edits them or when
 * instructions are skipped, are recorded as a gap of the next instruction.
 */
@ThreadSafe
final class Recorder implements StepObserver, MemoryListener, CPUListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(Recorder.class);
    private static final int MAX_CELLS = 16;

    private final CPU cpu;
    private final CPUContext cpuContext;
    private final MemoryContext<?> memory;
    private final List<Symbol<?>> registers;
    private final Recording recording;
    private final RecordingOptions options;
    private final Runnable onEnd;
    private final AtomicBoolean stopped = new AtomicBoolean();
    private volatile boolean resynchronize = true;
    private volatile Thread stepThread;

    // Only the emulation thread uses these
    private final List<Step.Write> writes = new ArrayList<>();
    private final List<Step.Transfer> inputs = new ArrayList<>();
    private final List<Step.Transfer> outputs = new ArrayList<>();
    private final boolean[] failedRegisters;
    private boolean inStep;
    private boolean skipped;
    private long[] state;
    private long[] start;
    private Step.RegisterChanges gap;
    private int address;
    private String instruction;
    private String interrupt;
    private boolean discontinuous;
    private long lastNextAddress = -1;
    private long nextIndex;

    /**
     * @param registers number value symbols, in the order of the header of the recording
     * @param onEnd     called when the recording ends itself
     */
    Recorder(CPU cpu, CPUContext cpuContext, MemoryContext<?> memory, List<Symbol<?>> registers, Recording recording,
             RecordingOptions options, Runnable onEnd) {
        this.cpu = Objects.requireNonNull(cpu);
        this.cpuContext = Objects.requireNonNull(cpuContext);
        this.memory = memory;
        this.registers = List.copyOf(registers);
        this.recording = Objects.requireNonNull(recording);
        this.options = Objects.requireNonNull(options);
        this.onEnd = Objects.requireNonNull(onEnd);
        this.failedRegisters = new boolean[registers.size()];
        this.nextIndex = recording.getEndIndex();
    }

    void start() {
        cpuContext.addCPUListener(this);
        if (memory != null) {
            memory.addMemoryListener(this);
        }
        cpu.setStepObserver(this);
    }

    /**
     * Stops recording. The instruction which is just executed may still come, but it is not recorded.
     *
     * @return false if it was already stopped
     */
    boolean stop() {
        if (!stopped.compareAndSet(false, true)) {
            return false;
        }
        cpu.setStepObserver(null);
        if (memory != null) {
            memory.removeMemoryListener(this);
        }
        cpuContext.removeCPUListener(this);
        return true;
    }

    @Override
    public void beforeStep(int address) {
        inStep = false;
        if (stopped.get()) {
            return;
        }
        if (recording.isPaused() || (options.hasRange() && (address < options.getFrom() || address > options.getTo()))) {
            skipped = true;
            return;
        }
        try {
            stepThread = Thread.currentThread();
            this.address = address;
            instruction = decode(address);
            interrupt = null;
            writes.clear();
            inputs.clear();
            outputs.clear();
            gap = Step.RegisterChanges.NONE;
            discontinuous = skipped || (lastNextAddress >= 0 && address != lastNextAddress);

            boolean synchronize = resynchronize;
            resynchronize = false;
            if (state == null) {
                state = readRegisters();
            } else if (synchronize || skipped) {
                long[] now = readRegisters();
                gap = Step.RegisterChanges.between(state, now);
                start = state;
                state = now;
            }
            if (gap.isEmpty()) {
                start = state;
            }
            skipped = false;
            inStep = true;
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Override
    public void input(String source, int address, Object value) {
        if (inStep) {
            inputs.add(new Step.Transfer(source, address, Value.of(value)));
        }
    }

    @Override
    public void output(String source, int address, Object value) {
        if (inStep) {
            outputs.add(new Step.Transfer(source, address, Value.of(value)));
        }
    }

    @Override
    public void interrupt(String description) {
        if (inStep) {
            interrupt = description;
        }
    }

    @Override
    public void memoryChanged(int from, int to) {
        if (!inStep || Thread.currentThread() != stepThread) {
            return;
        }
        try {
            if (to - from < MAX_CELLS) {
                for (int i = from; i <= to; i++) {
                    writes.add(Step.Write.cell(i, Value.of(memory.peek(i))));
                }
            } else {
                writes.add(Step.Write.range(from, to));
            }
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Override
    public void afterStep(int nextAddress, long cycles, CPU.RunState runState) {
        if (!inStep) {
            return;
        }
        inStep = false;
        // Writes of the instruction may come after the memory listener is removed
        if (stopped.get()) {
            return;
        }
        try {
            long[] now = readRegisters();
            Step.RegisterChanges changes = Step.RegisterChanges.between(state, now);
            state = now;
            Step step = new Step(nextIndex, address, instruction, interrupt, nextAddress, cycles, runState,
                    discontinuous, gap, changes, writes, inputs, outputs);
            lastNextAddress = nextAddress & 0xFFFFFFFFL;
            if (recording.add(step, start)) {
                nextIndex++;
            } else if (stop()) {
                onEnd.run();
            }
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Override
    public void internalStateChanged() {
        resynchronize = true;
    }

    private void fail(RuntimeException e) {
        LOGGER.error("Recording of instructions failed", e);
        inStep = false;
        recording.fail("Recording failed: " + e);
        if (stop()) {
            onEnd.run();
        }
    }

    private String decode(int address) {
        try {
            Decoder decoder = cpuContext.getDecoder();
            return decoder == null ? "" : decoder.decode(address).getText();
        } catch (InvalidInstructionException e) {
            return "(invalid instruction)";
        } catch (RuntimeException e) {
            return "(cannot decode: " + e.getMessage() + ")";
        }
    }

    private long[] readRegisters() {
        long[] values = new long[registers.size()];
        for (int i = 0; i < values.length; i++) {
            try {
                values[i] = registers.get(i).getNumber();
            } catch (RuntimeException e) {
                values[i] = state != null ? state[i] : 0;
                if (!failedRegisters[i]) {
                    failedRegisters[i] = true;
                    LOGGER.warn("Symbol '{}' cannot be read; its value is not recorded", registers.get(i).getName(), e);
                }
            }
        }
        return values;
    }
}
