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

import net.emustudio.emulib.plugin.cpu.CPU;
import net.jcip.annotations.Immutable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One recorded instruction, or an interrupt which the CPU accepted instead of an instruction.
 */
@Immutable
public final class Step {
    private final long index;
    private final int address;
    private final String instruction;
    private final String interrupt;
    private final int nextAddress;
    private final long cycles;
    private final CPU.RunState state;
    private final boolean discontinuous;
    private final RegisterChanges gap;
    private final RegisterChanges changes;
    private final List<Write> writes;
    private final List<Transfer> inputs;
    private final List<Transfer> outputs;

    /**
     * @param index         number of the step in the recording, from 0
     * @param address       address of the instruction
     * @param instruction   instruction as it was before it was executed
     * @param interrupt     description of the accepted interrupt, or null
     * @param nextAddress   address of the next instruction
     * @param cycles        number of cycles
     * @param state         state of the CPU after the step
     * @param discontinuous true if the previous recorded step did not lead here
     * @param gap           registers which changed since the previous recorded step, outside of instructions
     * @param changes       registers which the step changed
     * @param writes        writes to the memory
     * @param inputs        values which the step read from devices
     * @param outputs       values which the step wrote to devices
     */
    public Step(long index, int address, String instruction, String interrupt, int nextAddress, long cycles,
                CPU.RunState state, boolean discontinuous, RegisterChanges gap, RegisterChanges changes,
                List<Write> writes, List<Transfer> inputs, List<Transfer> outputs) {
        this.index = index;
        this.address = address;
        this.instruction = Objects.requireNonNull(instruction);
        this.interrupt = interrupt;
        this.nextAddress = nextAddress;
        this.cycles = cycles;
        this.state = Objects.requireNonNull(state);
        this.discontinuous = discontinuous;
        this.gap = Objects.requireNonNull(gap);
        this.changes = Objects.requireNonNull(changes);
        this.writes = List.copyOf(writes);
        this.inputs = List.copyOf(inputs);
        this.outputs = List.copyOf(outputs);
    }

    public long getIndex() {
        return index;
    }

    public int getAddress() {
        return address;
    }

    public String getInstruction() {
        return instruction;
    }

    public Optional<String> getInterrupt() {
        return Optional.ofNullable(interrupt);
    }

    public int getNextAddress() {
        return nextAddress;
    }

    public long getCycles() {
        return cycles;
    }

    public CPU.RunState getState() {
        return state;
    }

    public boolean isDiscontinuous() {
        return discontinuous;
    }

    public RegisterChanges getGap() {
        return gap;
    }

    public RegisterChanges getChanges() {
        return changes;
    }

    public List<Write> getWrites() {
        return writes;
    }

    public List<Transfer> getInputs() {
        return inputs;
    }

    public List<Transfer> getOutputs() {
        return outputs;
    }

    /**
     * @param other another step
     * @return true if both steps did the same thing at the same address; changes do not matter
     */
    public boolean isRepeatOf(Step other) {
        return address == other.address && instruction.equals(other.instruction)
                && Objects.equals(interrupt, other.interrupt);
    }

    Step withIndex(long newIndex) {
        return new Step(newIndex, address, instruction, interrupt, nextAddress, cycles, state, discontinuous, gap, changes,
                writes, inputs, outputs);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Step)) {
            return false;
        }
        Step other = (Step) o;
        return index == other.index && address == other.address && nextAddress == other.nextAddress
                && cycles == other.cycles && discontinuous == other.discontinuous
                && instruction.equals(other.instruction) && Objects.equals(interrupt, other.interrupt)
                && state == other.state && gap.equals(other.gap) && changes.equals(other.changes)
                && writes.equals(other.writes) && inputs.equals(other.inputs) && outputs.equals(other.outputs);
    }

    @Override
    public int hashCode() {
        return Objects.hash(index, address, instruction);
    }

    @Override
    public String toString() {
        return "#" + index + " " + address + ": " + (interrupt != null ? "interrupt " + interrupt : instruction);
    }

    /**
     * New values of some registers, in the order of registers.
     */
    @Immutable
    public static final class RegisterChanges {
        public static final RegisterChanges NONE = new RegisterChanges(new int[0], new long[0]);

        private final int[] registers;
        private final long[] values;

        RegisterChanges(int[] registers, long[] values) {
            this.registers = registers;
            this.values = values;
        }

        /**
         * @param before values of registers before
         * @param after  values of registers after
         * @return registers whose values differ
         */
        public static RegisterChanges between(long[] before, long[] after) {
            int count = 0;
            for (int i = 0; i < after.length; i++) {
                if (before[i] != after[i]) {
                    count++;
                }
            }
            if (count == 0) {
                return NONE;
            }
            int[] registers = new int[count];
            long[] values = new long[count];
            int j = 0;
            for (int i = 0; i < after.length; i++) {
                if (before[i] != after[i]) {
                    registers[j] = i;
                    values[j++] = after[i];
                }
            }
            return new RegisterChanges(registers, values);
        }

        public int size() {
            return registers.length;
        }

        public boolean isEmpty() {
            return registers.length == 0;
        }

        public int register(int i) {
            return registers[i];
        }

        public long value(int i) {
            return values[i];
        }

        void applyTo(long[] state) {
            for (int i = 0; i < registers.length; i++) {
                state[registers[i]] = values[i];
            }
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof RegisterChanges && Arrays.equals(registers, ((RegisterChanges) o).registers)
                    && Arrays.equals(values, ((RegisterChanges) o).values);
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(registers) + Arrays.hashCode(values);
        }
    }

    /**
     * Write to one memory cell, or a change of many cells at once, for example when another memory bank becomes visible.
     */
    @Immutable
    public static final class Write {
        private final int from;
        private final int to;
        private final Value value;

        private Write(int from, int to, Value value) {
            this.from = from;
            this.to = to;
            this.value = value;
        }

        public static Write cell(int address, Value value) {
            return new Write(address, address, Objects.requireNonNull(value));
        }

        public static Write range(int from, int to) {
            if (to <= from) {
                throw new IllegalArgumentException("A range must have more cells than one");
            }
            return new Write(from, to, null);
        }

        public int getFrom() {
            return from;
        }

        public int getTo() {
            return to;
        }

        public boolean contains(int address) {
            return address >= from && address <= to;
        }

        /**
         * @return new value of the cell; empty for a range
         */
        public Optional<Value> getValue() {
            return Optional.ofNullable(value);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Write && ((Write) o).from == from && ((Write) o).to == to
                    && Objects.equals(((Write) o).value, value);
        }

        @Override
        public int hashCode() {
            return Objects.hash(from, to, value);
        }
    }

    /**
     * Value which went between the CPU and a device.
     */
    @Immutable
    public static final class Transfer {
        private final String source;
        private final int address;
        private final Value value;

        public Transfer(String source, int address, Value value) {
            this.source = Objects.requireNonNull(source);
            this.address = address;
            this.value = Objects.requireNonNull(value);
        }

        public String getSource() {
            return source;
        }

        public int getAddress() {
            return address;
        }

        public Value getValue() {
            return value;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Transfer && ((Transfer) o).source.equals(source) && ((Transfer) o).address == address
                    && ((Transfer) o).value.equals(value);
        }

        @Override
        public int hashCode() {
            return Objects.hash(source, address, value);
        }
    }
}
