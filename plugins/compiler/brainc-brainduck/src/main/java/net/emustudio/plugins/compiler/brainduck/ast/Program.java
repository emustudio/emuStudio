/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck.ast;

import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.io.IntelHEX;

import java.util.ArrayList;
import java.util.List;

public class Program {
    private final List<Instruction> instructions = new ArrayList<>();

    public void add(Instruction instruction) {
        if (instruction != null) {
            instructions.add(instruction);
        }
    }

    public void generateCode(IntelHEX hex) {
        for (Instruction instruction : instructions) {
            instruction.generateCode(hex);
        }
    }

    public List<MemoryAnnotations.Entry> sourceAnnotations(long ownerId) {
        List<MemoryAnnotations.Entry> annotations = new ArrayList<>(instructions.size());
        for (int address = 0; address < instructions.size(); address++) {
            annotations.add(new MemoryAnnotations.Entry(ownerId, address, address, address + 1,
                    "source", "", instructions.get(address).position));
        }
        return annotations;
    }

    @Override
    public String toString() {
        return "Program{" +
                "instructions=" + instructions +
                '}';
    }
}
