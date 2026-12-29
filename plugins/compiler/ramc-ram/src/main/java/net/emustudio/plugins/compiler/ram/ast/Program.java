/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ram.ast;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamProgram;
import net.emustudio.plugins.memory.ram.api.RamValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A parsed RAM program. The instruction at index i has the address i. Labels are case-insensitive.
 */
public class Program {
    private final List<Instruction> instructions = new ArrayList<>();
    private final Map<String, RamLabel> labels = new LinkedHashMap<>();
    private final Map<RamLabel, SourceCodePosition> labelPositions = new LinkedHashMap<>();
    private final List<RamValue> inputs = new ArrayList<>();

    /**
     * Adds an instruction at the next address.
     *
     * @param instruction the instruction
     * @throws CompileException if the memory is full
     */
    public void add(Instruction instruction) {
        if (instructions.size() >= RamMemoryContext.SIZE) {
            throw new CompileException("The program does not fit into the memory (" + RamMemoryContext.SIZE
                    + " instructions)", instruction.getPosition());
        }
        instructions.add(instruction);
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
        RamLabel label = new RamLabel(instructions.size(), name);
        labels.put(key, label);
        labelPositions.put(label, position);
    }

    public void addInput(RamValue input) {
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
    public Map<RamLabel, SourceCodePosition> getLabels() {
        return Collections.unmodifiableMap(labelPositions);
    }

    /**
     * Creates the program for the memory.
     *
     * @return the program
     * @throws CompileException if a jump goes to an undefined label
     */
    public RamProgram build() {
        List<RamInstruction> result = new ArrayList<>();
        for (Instruction instruction : instructions) {
            result.add(instruction.resolve(this::findLabel));
        }
        return new RamProgram(result, new ArrayList<>(labels.values()), inputs);
    }

    private Optional<RamLabel> findLabel(String name) {
        return Optional.ofNullable(labels.get(normalize(name)));
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ENGLISH);
    }
}
