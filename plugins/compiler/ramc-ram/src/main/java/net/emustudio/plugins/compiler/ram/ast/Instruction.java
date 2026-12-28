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
package net.emustudio.plugins.compiler.ram.ast;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.jcip.annotations.Immutable;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * A parsed instruction. A jump knows only the name of its label until all labels are known.
 */
@Immutable
public final class Instruction {
    private final RamInstruction instruction;
    private final RamInstruction.Opcode jump;
    private final String target;
    private final SourceCodePosition position;
    private final SourceCodePosition targetPosition;

    private Instruction(RamInstruction instruction, RamInstruction.Opcode jump, String target,
                        SourceCodePosition position, SourceCodePosition targetPosition) {
        this.instruction = instruction;
        this.jump = jump;
        this.target = target;
        this.position = Objects.requireNonNull(position);
        this.targetPosition = targetPosition;
    }

    /**
     * Creates an instruction which is not a jump.
     *
     * @param instruction the instruction
     * @param position    position of the instruction in the source code
     * @return the parsed instruction
     */
    public static Instruction of(RamInstruction instruction, SourceCodePosition position) {
        return new Instruction(Objects.requireNonNull(instruction), null, null, position, null);
    }

    /**
     * Creates a jump.
     *
     * @param opcode         JMP, JZ or JGTZ
     * @param target         name of the label
     * @param position       position of the instruction in the source code
     * @param targetPosition position of the label name in the source code
     * @return the parsed instruction
     */
    public static Instruction jump(RamInstruction.Opcode opcode, String target, SourceCodePosition position,
                                   SourceCodePosition targetPosition) {
        return new Instruction(null, Objects.requireNonNull(opcode), Objects.requireNonNull(target), position,
                targetPosition);
    }

    public SourceCodePosition getPosition() {
        return position;
    }

    /**
     * Creates the instruction of the memory.
     *
     * @param labels finds a label by its name; empty if it is not defined
     * @return the instruction
     * @throws CompileException if the label of a jump is not defined
     */
    public RamInstruction resolve(Function<String, Optional<RamLabel>> labels) {
        if (instruction != null) {
            return instruction;
        }
        RamLabel label = labels.apply(target)
                .orElseThrow(() -> new CompileException("Undefined label: " + target, targetPosition));
        return RamInstruction.jump(jump, label);
    }
}
