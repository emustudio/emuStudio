/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ssem.ast;

import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.ssem.SSEMParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.OptionalInt;
import java.util.Map;
import java.util.function.BiConsumer;

import static net.emustudio.plugins.compiler.ssem.CompilerChecks.*;

public class Program {
    private final Map<Integer, Instruction> instructions = new HashMap<>();
    private int startLine;
    private boolean startLineDefined;

    public void setStartLine(int startLine, SourceCodePosition position) {
        checkStartLineDefined(startLineDefined, position, this.startLine);
        checkLineOutOfBounds(position, startLine);
        this.startLine = startLine;
        startLineDefined = true;
    }

    public int getStartLine() {
        return startLine;
    }

    public OptionalInt getEntryPoint() {
        return startLineDefined ? OptionalInt.of(startLine * Integer.BYTES) : OptionalInt.empty();
    }

    public void add(int line, Instruction instruction, SourceCodePosition position) {
        checkDuplicateLineDefinition(instructions.containsKey(line), position, line);
        checkLineOutOfBounds(position, line);
        instructions.put(line, instruction);
    }

    public void forEach(BiConsumer<Integer, Instruction> processor) {
        instructions.forEach(processor);
    }

    public Map<Integer, Instruction> getInstructions() {
        return Collections.unmodifiableMap(instructions);
    }

    public List<MemoryAnnotations.Entry> sourceAnnotations(long ownerId) {
        List<MemoryAnnotations.Entry> annotations = new ArrayList<>(instructions.size());
        forEach((line, instruction) -> {
            if (instruction.tokenType != SSEMParser.NUM && instruction.tokenType != SSEMParser.BNUM) {
                int address = line * 4;
                annotations.add(new MemoryAnnotations.Entry(ownerId, address, address, address + 1,
                        "source", "", instruction.position));
            }
        });
        return annotations;
    }

    public String toString() {
        StringBuffer buffer = new StringBuffer();
        buffer.append(startLine).append(" start\n");
        forEach((line, instr) -> buffer.append(String.format("%02d %s\n", line, instr)));
        return buffer.toString();
    }
}
