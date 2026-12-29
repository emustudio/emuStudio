/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck.ast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Instructions of the program in the order of the source file.
 */
public class Program {
    private final List<Instruction> instructions = new ArrayList<>();

    public void add(Instruction instruction) {
        instructions.add(instruction);
    }

    public List<Instruction> getInstructions() {
        return Collections.unmodifiableList(instructions);
    }

    @Override
    public String toString() {
        return "Program{instructions=" + instructions + "}";
    }
}
