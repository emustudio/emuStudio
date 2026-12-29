/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.recording;

import net.emustudio.emulib.plugin.cpu.CPU;
import net.jcip.annotations.NotThreadSafe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Encoding of pages. A page starts with the values of all registers. Every step then holds only what is needed: its
 * address only if the previous step does not lead there, and only registers which changed. Texts are written once in a
 * page; later they refer to the first occurrence. Numbers are variable-length.
 */
final class PageCodec {
    private static final int ADDRESS = 1;
    private static final int INTERRUPT = 1 << 1;
    private static final int CYCLES = 1 << 2;
    private static final int STATE = 1 << 3;
    private static final int GAP = 1 << 4;
    private static final int CHANGES = 1 << 5;
    private static final int WRITES = 1 << 6;
    private static final int INPUTS = 1 << 7;
    private static final int OUTPUTS = 1 << 8;
    private static final int DISCONTINUOUS = 1 << 9;
    private static final int READS = 1 << 10;

    private PageCodec() {
    }

    /**
     * Decodes a page.
     *
     * @param page      encoded page
     * @param registers number of registers in the recording
     * @return decoded page
     * @throws IOException if the page is damaged
     */
    static Page decode(EncodedPage page, int registers) throws IOException {
        try {
            Reader reader = new Reader(page.getData());
            long[] start = new long[registers];
            for (int i = 0; i < registers; i++) {
                start[i] = reader.readLong();
            }
            List<Step> steps = new ArrayList<>(page.getCount());
            long previousNext = -1;
            for (int i = 0; i < page.getCount(); i++) {
                int flags = reader.readInt();
                if ((flags & ADDRESS) == 0 && previousNext < 0) {
                    throw new IOException("The first step of a page has no address");
                }
                int address = (flags & ADDRESS) != 0 ? reader.readInt() : (int) previousNext;
                String instruction = reader.readString();
                String interrupt = (flags & INTERRUPT) != 0 ? reader.readString() : null;
                int nextAddress = (int) (address + reader.readSignedLong());
                long cycles = (flags & CYCLES) != 0 ? reader.readLong() : 0;
                CPU.RunState state = (flags & STATE) != 0 ? runState(reader.readString()) : CPU.RunState.STATE_RUNNING;
                Step.RegisterChanges gap = (flags & GAP) != 0 ? reader.readChanges(registers) : Step.RegisterChanges.NONE;
                Step.RegisterChanges changes = (flags & CHANGES) != 0 ? reader.readChanges(registers) : Step.RegisterChanges.NONE;
                List<Step.Access> reads = (flags & READS) != 0 ? reader.readAccesses() : List.of();
                List<Step.Access> writes = (flags & WRITES) != 0 ? reader.readAccesses() : List.of();
                List<Step.Transfer> inputs = (flags & INPUTS) != 0 ? reader.readTransfers() : List.of();
                List<Step.Transfer> outputs = (flags & OUTPUTS) != 0 ? reader.readTransfers() : List.of();
                steps.add(new Step(page.getFirstIndex() + i, address, instruction, interrupt, nextAddress, cycles, state,
                        (flags & DISCONTINUOUS) != 0, gap, changes, reads, writes, inputs, outputs));
                previousNext = nextAddress & 0xFFFFFFFFL;
            }
            if (!reader.isAtEnd()) {
                throw new IOException("The page has extra data");
            }
            return new Page(page.getFirstIndex(), start, steps);
        } catch (RuntimeException e) {
            throw new IOException("The page is damaged", e);
        }
    }

    private static CPU.RunState runState(String name) throws IOException {
        try {
            return CPU.RunState.valueOf(name);
        } catch (IllegalArgumentException e) {
            throw new IOException("Unknown state of the CPU: " + name);
        }
    }

    /**
     * Encoder of one page. Steps are added one by one.
     */
    @NotThreadSafe
    static final class Writer {
        private final long firstIndex;
        private final Map<String, Integer> texts = new HashMap<>();
        private byte[] buffer = new byte[4096];
        private int size;
        private int count;
        private long previousNext = -1;

        /**
         * @param firstIndex index of the first step
         * @param start      values of all registers before the first step, before its gap
         */
        Writer(long firstIndex, long[] start) {
            this.firstIndex = firstIndex;
            for (long value : start) {
                writeLong(value);
            }
        }

        long getFirstIndex() {
            return firstIndex;
        }

        long getEndIndex() {
            return firstIndex + count;
        }

        int getCount() {
            return count;
        }

        void add(Step step) {
            int flags = 0;
            if (step.getAddress() != previousNext) {
                flags |= ADDRESS;
            }
            String interrupt = step.getInterrupt().orElse(null);
            if (interrupt != null) {
                flags |= INTERRUPT;
            }
            if (step.getCycles() != 0) {
                flags |= CYCLES;
            }
            if (step.getState() != CPU.RunState.STATE_RUNNING) {
                flags |= STATE;
            }
            if (!step.getGap().isEmpty()) {
                flags |= GAP;
            }
            if (!step.getChanges().isEmpty()) {
                flags |= CHANGES;
            }
            if (!step.getReads().isEmpty()) {
                flags |= READS;
            }
            if (!step.getWrites().isEmpty()) {
                flags |= WRITES;
            }
            if (!step.getInputs().isEmpty()) {
                flags |= INPUTS;
            }
            if (!step.getOutputs().isEmpty()) {
                flags |= OUTPUTS;
            }
            if (step.isDiscontinuous()) {
                flags |= DISCONTINUOUS;
            }

            writeInt(flags);
            if ((flags & ADDRESS) != 0) {
                writeInt(step.getAddress());
            }
            writeString(step.getInstruction());
            if (interrupt != null) {
                writeString(interrupt);
            }
            writeSignedLong((long) step.getNextAddress() - step.getAddress());
            if ((flags & CYCLES) != 0) {
                writeLong(step.getCycles());
            }
            if ((flags & STATE) != 0) {
                writeString(step.getState().name());
            }
            if ((flags & GAP) != 0) {
                writeChanges(step.getGap());
            }
            if ((flags & CHANGES) != 0) {
                writeChanges(step.getChanges());
            }
            if ((flags & READS) != 0) {
                writeAccesses(step.getReads());
            }
            if ((flags & WRITES) != 0) {
                writeAccesses(step.getWrites());
            }
            if ((flags & INPUTS) != 0) {
                writeTransfers(step.getInputs());
            }
            if ((flags & OUTPUTS) != 0) {
                writeTransfers(step.getOutputs());
            }
            previousNext = step.getNextAddress() & 0xFFFFFFFFL;
            count++;
        }

        /**
         * @return the page with all steps added so far; the writer can go on
         */
        EncodedPage toPage() {
            return new EncodedPage(firstIndex, count, Arrays.copyOf(buffer, size));
        }

        private void writeChanges(Step.RegisterChanges changes) {
            writeInt(changes.size());
            int previous = -1;
            for (int i = 0; i < changes.size(); i++) {
                writeInt(changes.register(i) - previous);
                writeLong(changes.value(i));
                previous = changes.register(i);
            }
        }

        private void writeAccesses(List<Step.Access> accesses) {
            writeInt(accesses.size());
            for (Step.Access access : accesses) {
                writeInt(access.getFrom());
                writeInt(access.getTo() - access.getFrom());
                access.getValue().ifPresent(this::writeValue);
            }
        }

        private void writeTransfers(List<Step.Transfer> transfers) {
            writeInt(transfers.size());
            for (Step.Transfer transfer : transfers) {
                writeString(transfer.getSource());
                writeInt(transfer.getAddress());
                writeValue(transfer.getValue());
            }
        }

        private void writeValue(Value value) {
            writeInt(value.getBits());
            if (value.isNumber()) {
                writeLong(value.getNumber());
            } else {
                writeString(value.getText());
            }
        }

        private void writeString(String text) {
            Integer known = texts.get(text);
            if (known != null) {
                writeInt(known);
                return;
            }
            texts.put(text, texts.size() + 1);
            writeInt(0);
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            writeInt(bytes.length);
            ensure(bytes.length);
            System.arraycopy(bytes, 0, buffer, size, bytes.length);
            size += bytes.length;
        }

        private void writeInt(int value) {
            writeLong(value & 0xFFFFFFFFL);
        }

        private void writeSignedLong(long value) {
            writeLong((value << 1) ^ (value >> 63));
        }

        private void writeLong(long value) {
            ensure(10);
            while ((value & ~0x7FL) != 0) {
                buffer[size++] = (byte) ((value & 0x7F) | 0x80);
                value >>>= 7;
            }
            buffer[size++] = (byte) value;
        }

        private void ensure(int more) {
            if (size + more > buffer.length) {
                buffer = Arrays.copyOf(buffer, Math.max(buffer.length * 2, size + more));
            }
        }
    }

    private static final class Reader {
        private final byte[] data;
        private final List<String> texts = new ArrayList<>();
        private int position;

        Reader(byte[] data) {
            this.data = data;
        }

        boolean isAtEnd() {
            return position == data.length;
        }

        long readLong() throws IOException {
            long result = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (position >= data.length) {
                    throw new IOException("The page ends too early");
                }
                byte b = data[position++];
                result |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    return result;
                }
            }
            throw new IOException("A number is too long");
        }

        long readSignedLong() throws IOException {
            long value = readLong();
            return (value >>> 1) ^ -(value & 1);
        }

        int readInt() throws IOException {
            long value = readLong();
            if ((value >>> 32) != 0) {
                throw new IOException("A number is too big");
            }
            return (int) value;
        }

        int readCount() throws IOException {
            int count = readInt();
            if (count < 0 || count > data.length - position) {
                throw new IOException("A count is too big");
            }
            return count;
        }

        String readString() throws IOException {
            int reference = readInt();
            if (reference != 0) {
                if (reference < 0 || reference > texts.size()) {
                    throw new IOException("Unknown text");
                }
                return texts.get(reference - 1);
            }
            int length = readCount();
            String text = new String(data, position, length, StandardCharsets.UTF_8);
            position += length;
            texts.add(text);
            return text;
        }

        Step.RegisterChanges readChanges(int registers) throws IOException {
            int count = readCount();
            int[] indexes = new int[count];
            long[] values = new long[count];
            int previous = -1;
            for (int i = 0; i < count; i++) {
                int register = previous + readInt();
                if (register <= previous || register >= registers) {
                    throw new IOException("Unknown register");
                }
                indexes[i] = register;
                values[i] = readLong();
                previous = register;
            }
            return new Step.RegisterChanges(indexes, values);
        }

        List<Step.Access> readAccesses() throws IOException {
            int count = readCount();
            List<Step.Access> accesses = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int from = readInt();
                int length = readInt();
                accesses.add(length == 0 ? Step.Access.cell(from, readValue()) : Step.Access.range(from, from + length));
            }
            return accesses;
        }

        List<Step.Transfer> readTransfers() throws IOException {
            int count = readCount();
            List<Step.Transfer> transfers = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String source = readString();
                int address = readInt();
                transfers.add(new Step.Transfer(source, address, readValue()));
            }
            return transfers;
        }

        Value readValue() throws IOException {
            int bits = readInt();
            if (bits == 0) {
                return Value.text(readString());
            }
            return Value.number(readLong(), bits);
        }
    }
}
