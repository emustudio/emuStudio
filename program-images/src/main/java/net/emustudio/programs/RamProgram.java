/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.programs;

import net.emustudio.plugins.compiler.ram.ast.Instruction;
import net.emustudio.plugins.compiler.ram.ast.Label;
import net.emustudio.plugins.compiler.ram.ast.Value;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamValue;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputFilter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** An immutable RAM program and the layout of its .bram image. */
public final class RamProgram {
    private static final ObjectInputFilter IMAGE_FILTER = ProgramImageIO.filter(
            "java.lang.Enum;" + Instruction.class.getName() + ";" + Label.class.getName() + ";"
                    + Value.class.getName() + ";" + RamInstruction.Opcode.class.getName() + ";"
                    + RamInstruction.Direction.class.getName() + ";" + RamValue.Type.class.getName() + ";");

    public final Map<Integer, Instruction> cells;
    public final Map<Integer, String> labels;
    public final List<Value> inputs;

    public RamProgram(Map<Integer, Instruction> cells, Map<Integer, String> labels, List<Value> inputs) {
        this.cells = Map.copyOf(cells);
        this.labels = Map.copyOf(labels);
        this.inputs = List.copyOf(inputs);
    }

    public static RamProgram read(Path path) throws IOException, ClassNotFoundException {
        try {
            return ProgramImageIO.read(path, IMAGE_FILTER, input -> {
                var labels = ProgramImageIO.readMap(input, String.class);
                var inputs = ProgramImageIO.readList(input, Value.class);
                var cells = ProgramImageIO.readMap(input, Instruction.class);
                return new RamProgram(cells, labels, inputs);
            });
        } catch (ClassCastException | NullPointerException malformedImage) {
            var failure = new InvalidObjectException("Invalid RAM memory image contents");
            failure.initCause(malformedImage);
            throw failure;
        }
    }

    public void write(Path path) throws IOException {
        ProgramImageIO.write(path, new HashMap<>(labels), new ArrayList<>(inputs), new HashMap<>(cells));
    }
}
