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
package net.emustudio.plugins.compiler.rasp.ast;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.memory.rasp.api.RaspInstruction;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.emustudio.plugins.memory.rasp.api.RaspProgram;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A parsed RASP program. Instructions go to consecutive addresses from the origin, which is 20 unless the program sets
 * it with {@code org}; the registers are below it. Labels are case-insensitive.
 */
public class Program {
    public static final int DEFAULT_ORIGIN = 20;

    private final List<Instruction> instructions = new ArrayList<>();
    private final Map<String, RaspLabel> labels = new LinkedHashMap<>();
    private final Map<RaspLabel, SourceCodePosition> labelPositions = new LinkedHashMap<>();
    private final List<Integer> inputs = new ArrayList<>();
    private final BitSet used = new BitSet();
    private int address = DEFAULT_ORIGIN;

    /**
     * Sets the address of the next instruction.
     *
     * @param origin   the address
     * @param position position of the {@code org} in the source code
     * @throws CompileException if the address is out of the memory
     */
    public void setOrigin(int origin, SourceCodePosition position) {
        if (origin < 0 || origin >= RaspMemoryContext.SIZE) {
            throw new CompileException("Address is out of the memory (0 - " + (RaspMemoryContext.SIZE - 1) + "): "
                    + origin, position);
        }
        address = origin;
    }

    public int getAddress() {
        return address;
    }

    /**
     * Adds an instruction at the next address.
     *
     * @param instruction the instruction; it must have the address of {@link #getAddress()}
     * @throws CompileException if the instruction does not fit into the memory, or another one is at its address
     */
    public void add(Instruction instruction) {
        int length = instruction.getInstruction().getLength();
        if (address + length > RaspMemoryContext.SIZE) {
            throw new CompileException("The program does not fit into the memory (" + RaspMemoryContext.SIZE
                    + " cells)", instruction.getPosition());
        }
        int clash = used.nextSetBit(address);
        if (clash >= 0 && clash < address + length) {
            throw new CompileException("Address " + clash + " is used by another instruction", instruction.getPosition());
        }
        used.set(address, address + length);
        instructions.add(instruction);
        address += length;
    }

    /**
     * Defines a label at the next address.
     *
     * @param name     name of the label
     * @param position position of the label in the source code
     * @throws CompileException if the label is already defined
     */
    public void addLabel(String name, SourceCodePosition position) {
        String key = normalize(name);
        if (labels.containsKey(key)) {
            throw new CompileException("Label is already defined: " + name, position);
        }
        RaspLabel label = new RaspLabel(address, name);
        labels.put(key, label);
        labelPositions.put(label, position);
    }

    public void addInput(int input) {
        inputs.add(input);
    }

    public List<Instruction> getInstructions() {
        return Collections.unmodifiableList(instructions);
    }

    /**
     * Returns the labels with their positions in the source code, in the order of their definition.
     *
     * @return the labels
     */
    public Map<RaspLabel, SourceCodePosition> getLabels() {
        return Collections.unmodifiableMap(labelPositions);
    }

    /**
     * Returns where the program starts.
     *
     * @return address of the first instruction in the source code; the origin if there is none
     */
    public int getEntryPoint() {
        return instructions.isEmpty() ? address : instructions.get(0).getAddress();
    }

    /**
     * Creates the program for the memory.
     *
     * @return the program
     * @throws CompileException if a jump goes to an undefined label
     */
    public RaspProgram build() {
        Map<Integer, Integer> cells = new HashMap<>();
        for (Instruction instruction : instructions) {
            RaspInstruction raspInstruction = instruction.getInstruction();
            cells.put(instruction.getAddress(), raspInstruction.getCode());
            if (raspInstruction.getLength() > 1) {
                cells.put(instruction.getAddress() + 1, instruction.resolveOperand(this::findLabel));
            }
        }
        return new RaspProgram(cells, new ArrayList<>(labels.values()), inputs, getEntryPoint());
    }

    private Optional<RaspLabel> findLabel(String name) {
        return Optional.ofNullable(labels.get(normalize(name)));
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ENGLISH);
    }
}
