/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ssem.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;

import static net.emustudio.plugins.compiler.ssem.CompilerChecks.*;

public class Program {
    private final Map<Integer, Instruction> instructions = new HashMap<>();
    private final Map<Integer, SourceCodePosition> positions = new HashMap<>();
    private int startLine;
    private boolean startLineDefined;

    public void setStartLine(int startLine, SourceCodePosition pos) {
        checkStartLineDefined(startLineDefined, pos, this.startLine);
        checkLineOutOfBounds(pos, startLine);
        this.startLine = startLine;
        startLineDefined = true;
    }

    public int getStartLine() {
        return startLine;
    }

    public void add(int line, Instruction instruction, SourceCodePosition pos) {
        checkDuplicateLineDefinition(instructions.containsKey(line), pos, line);
        checkLineOutOfBounds(pos, line);
        instructions.put(line, instruction);
        if (pos != null) {
            positions.put(line, pos);
        }
    }

    /**
     * Returns the position of a line in the source file.
     *
     * @param line line of the memory
     * @return position, or empty if the line is not defined
     */
    public Optional<SourceCodePosition> getPosition(int line) {
        return Optional.ofNullable(positions.get(line));
    }

    public void forEach(BiConsumer<Integer, Instruction> processor) {
        instructions.forEach(processor);
    }

    public Map<Integer, Instruction> getInstructions() {
        return Collections.unmodifiableMap(instructions);
    }

    public String toString() {
        StringBuilder buffer = new StringBuilder();
        buffer.append(startLine).append(" start\n");
        forEach((line, instr) -> buffer.append(String.format("%02d %s\n", line, instr)));
        return buffer.toString();
    }
}
