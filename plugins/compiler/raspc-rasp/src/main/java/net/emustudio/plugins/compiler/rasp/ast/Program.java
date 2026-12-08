/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.rasp.ast;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.antlr.ParsingUtils;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;

import java.io.*;
import java.nio.file.Path;
import java.util.*;

import static net.emustudio.plugins.memory.rasp.api.RaspMemoryContext.READ;

public class Program {
    private final static Set<Integer> nonNegative = Set.of(READ, 3, 5, 6, 8, 10, 12, 14);
    private final List<Instruction> instructions = new ArrayList<>();
    private final Map<String, Label> labels = new HashMap<>();
    private final List<Integer> inputs = new ArrayList<>();
    private final String fileName;

    public Program(String fileName) {
        this.fileName = Objects.requireNonNull(fileName);
    }

    public void add(Instruction instruction) {
        this.instructions.add(instruction);
    }

    public void add(Label label) {
        String labelNorm = ParsingUtils.normalizeId(label.getLabel());
        if (labels.containsKey(labelNorm)) {
            throw new CompileException(new SourceCodePosition(label.line, label.column, fileName), "Label is already defined!");
        }
        this.labels.put(labelNorm, label);
    }

    public void add(int input) {
        this.inputs.add(input);
    }

    public Map<Integer, Integer> compile(Map<Integer, SourceCodePosition> sourcePositions) {
        Map<Integer, Integer> compiled = new HashMap<>();

        for (Instruction instruction : instructions) {
            check(instruction);
            int address = instruction.address;
            SourceCodePosition position = new SourceCodePosition(instruction.line, instruction.column, fileName);
            Integer operand = instruction.operand;
            if (instruction.id != null) {
                operand = getLabel(instruction.id)
                        .orElseThrow(() -> new CompileException(position, "Label is not defined")).getAddress();
            }

            compiled.put(address, instruction.opcode);
            sourcePositions.put(address, position);
            if (operand != null) {
                compiled.put(address + 1, operand);
                // A later ORG can put an operand on a previously emitted opcode.
                sourcePositions.remove(address + 1);
            }
        }
        return compiled;
    }

    public void loadIntoMemory(RaspMemoryContext memory, Map<Integer, Integer> compiled) {
        memory.setLabels(new ArrayList<>(labels.values()));
        memory.setInputs(new ArrayList<>(inputs));
        for (Map.Entry<Integer, Integer> cell : compiled.entrySet()) {
            memory.write(cell.getKey(), cell.getValue());
        }
    }

    public void saveToFile(Path filename, Map<Integer, Integer> compiled) throws IOException {
        RaspMemoryContext.serialize(filename, getProgramLocation(compiled), labels.values(), compiled, inputs);
    }

    public int getProgramLocation(Map<Integer, Integer> compiled) {
        return compiled.keySet().stream().min(Comparator.naturalOrder()).orElse(0);
    }

    private Optional<Label> getLabel(String name) {
        String labelNorm = ParsingUtils.normalizeId(name);
        return Optional.ofNullable(labels.get(labelNorm));
    }

    private void check(Instruction instruction) {
        if (nonNegative.contains(instruction.opcode)) {
            if (instruction.operand != null && instruction.operand < 0) {
                throw new CompileException(new SourceCodePosition(instruction.line, instruction.column, fileName), "Register number cannot be negative");
            }
        }
    }
}
