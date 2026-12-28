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
package net.emustudio.plugins.memory.ram.api;

import net.emustudio.emulib.io.FileType;
import net.jcip.annotations.Immutable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A compiled RAM program: instructions from address 0, labels, and the symbols of the input tape.
 * <p>
 * The compiler publishes it, and the memory loads it. It is saved as a program image ({@code .bram}).
 */
@Immutable
public final class RamProgram {
    public static final FileType IMAGE = new FileType("RAM program image", "bram");

    private static final int MAGIC = 0x4252414D; // "BRAM"
    private static final int VERSION = 1;
    private static final int MAX_COUNT = 1 << 20;

    private final List<RamInstruction> instructions;
    private final List<RamLabel> labels;
    private final List<RamValue> inputs;

    public RamProgram(List<RamInstruction> instructions, List<RamLabel> labels, List<RamValue> inputs) {
        this.instructions = List.copyOf(instructions);
        this.labels = List.copyOf(labels);
        this.inputs = List.copyOf(inputs);
    }

    /**
     * Returns the instructions. The instruction at index i has the address i.
     *
     * @return the instructions
     */
    public List<RamInstruction> getInstructions() {
        return instructions;
    }

    public List<RamLabel> getLabels() {
        return labels;
    }

    /**
     * Returns the symbols which the program wants on the input tape.
     *
     * @return the symbols; empty if the program does not say
     */
    public List<RamValue> getInputs() {
        return inputs;
    }

    /**
     * Saves the program as a program image.
     *
     * @param file the file
     * @throws IOException if the file cannot be written
     */
    public void save(Path file) throws IOException {
        try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            output.writeInt(inputs.size());
            for (RamValue input : inputs) {
                writeValue(output, input);
            }
            output.writeInt(labels.size());
            for (RamLabel label : labels) {
                writeLabel(output, label);
            }
            output.writeInt(instructions.size());
            for (RamInstruction instruction : instructions) {
                output.writeByte(instruction.getOpcode().ordinal());
                output.writeByte(instruction.getDirection().ordinal());
                if (instruction.getLabel().isPresent()) {
                    output.writeByte(1);
                    writeLabel(output, instruction.getLabel().get());
                } else if (instruction.getOperand().isPresent()) {
                    output.writeByte(2);
                    writeValue(output, instruction.getOperand().get());
                } else {
                    output.writeByte(0);
                }
            }
        }
    }

    /**
     * Reads a program image.
     *
     * @param file the file
     * @return the program
     * @throws IOException if the file cannot be read, or it is not a program image
     */
    public static RamProgram load(Path file) throws IOException {
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (input.readInt() != MAGIC) {
                throw new IOException("It is not a RAM program image");
            }
            int version = input.readInt();
            if (version != VERSION) {
                throw new IOException("Unsupported version of the RAM program image: " + version);
            }
            List<RamValue> inputs = new ArrayList<>();
            for (int i = readCount(input); i > 0; i--) {
                inputs.add(readValue(input));
            }
            List<RamLabel> labels = new ArrayList<>();
            for (int i = readCount(input); i > 0; i--) {
                labels.add(readLabel(input));
            }
            List<RamInstruction> instructions = new ArrayList<>();
            for (int i = readCount(input); i > 0; i--) {
                instructions.add(readInstruction(input));
            }
            return new RamProgram(instructions, labels, inputs);
        } catch (EOFException e) {
            throw new IOException("The RAM program image is incomplete", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("The RAM program image is damaged: " + e.getMessage(), e);
        }
    }

    private static RamInstruction readInstruction(DataInputStream input) throws IOException {
        RamInstruction.Opcode opcode = readEnum(input, RamInstruction.Opcode.values());
        RamInstruction.Direction direction = readEnum(input, RamInstruction.Direction.values());
        int kind = input.readByte();
        switch (kind) {
            case 0:
                if (opcode != RamInstruction.Opcode.HALT) {
                    throw new IOException("The RAM program image is damaged: " + opcode + " has no operand");
                }
                return RamInstruction.halt();
            case 1:
                return RamInstruction.jump(opcode, readLabel(input));
            case 2:
                return RamInstruction.of(opcode, direction, readValue(input));
            default:
                throw new IOException("The RAM program image is damaged: unknown operand kind " + kind);
        }
    }

    private static void writeValue(DataOutputStream output, RamValue value) throws IOException {
        if (value.getType() == RamValue.Type.NUMBER) {
            output.writeByte(0);
            output.writeInt(value.getNumber());
        } else {
            output.writeByte(1);
            output.writeUTF(value.getString());
        }
    }

    private static RamValue readValue(DataInputStream input) throws IOException {
        int type = input.readByte();
        switch (type) {
            case 0:
                return RamValue.number(input.readInt());
            case 1:
                return RamValue.string(input.readUTF());
            default:
                throw new IOException("The RAM program image is damaged: unknown value type " + type);
        }
    }

    private static void writeLabel(DataOutputStream output, RamLabel label) throws IOException {
        output.writeInt(label.getAddress());
        output.writeUTF(label.getName());
    }

    private static RamLabel readLabel(DataInputStream input) throws IOException {
        int address = input.readInt();
        return new RamLabel(address, input.readUTF());
    }

    private static int readCount(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > MAX_COUNT) {
            throw new IOException("The RAM program image is damaged: wrong count " + count);
        }
        return count;
    }

    private static <T extends Enum<T>> T readEnum(DataInputStream input, T[] values) throws IOException {
        int ordinal = input.readByte();
        if (ordinal < 0 || ordinal >= values.length) {
            throw new IOException("The RAM program image is damaged: unknown " + values[0].getDeclaringClass().getSimpleName()
                    + " " + ordinal);
        }
        return values[ordinal];
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        RamProgram that = (RamProgram) o;
        return instructions.equals(that.instructions) && labels.equals(that.labels) && inputs.equals(that.inputs);
    }

    @Override
    public int hashCode() {
        return Objects.hash(instructions, labels, inputs);
    }
}
