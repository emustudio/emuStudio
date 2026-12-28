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
import net.jcip.annotations.Immutable;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * A parsed instruction at its address. A jump knows only the name of its label until all labels are known.
 */
@Immutable
public final class Instruction {
    private final RaspInstruction instruction;
    private final int address;
    private final int operand;
    private final String target;
    private final SourceCodePosition position;
    private final SourceCodePosition targetPosition;

    private Instruction(RaspInstruction instruction, int address, int operand, String target,
                        SourceCodePosition position, SourceCodePosition targetPosition) {
        this.instruction = Objects.requireNonNull(instruction);
        this.address = address;
        this.operand = operand;
        this.target = target;
        this.position = Objects.requireNonNull(position);
        this.targetPosition = targetPosition;
    }

    /**
     * Creates an instruction which is not a jump.
     *
     * @param instruction the instruction
     * @param address     address of the instruction
     * @param operand     the operand; it is ignored by HALT
     * @param position    position of the instruction in the source code
     * @return the parsed instruction
     */
    public static Instruction of(RaspInstruction instruction, int address, int operand, SourceCodePosition position) {
        if (instruction.getKind() == RaspInstruction.Kind.ADDRESS) {
            throw new IllegalArgumentException(instruction + " needs a label");
        }
        return new Instruction(instruction, address, operand, null, position, null);
    }

    /**
     * Creates a jump.
     *
     * @param instruction    JMP, JZ or JGTZ
     * @param address        address of the instruction
     * @param target         name of the label
     * @param position       position of the instruction in the source code
     * @param targetPosition position of the label name in the source code
     * @return the parsed instruction
     */
    public static Instruction jump(RaspInstruction instruction, int address, String target,
                                   SourceCodePosition position, SourceCodePosition targetPosition) {
        if (instruction.getKind() != RaspInstruction.Kind.ADDRESS) {
            throw new IllegalArgumentException(instruction + " is not a jump");
        }
        return new Instruction(instruction, address, 0, Objects.requireNonNull(target), position, targetPosition);
    }

    public RaspInstruction getInstruction() {
        return instruction;
    }

    public int getAddress() {
        return address;
    }

    public SourceCodePosition getPosition() {
        return position;
    }

    /**
     * Finds the operand. The operand of a jump is the address of its label.
     *
     * @param labels finds a label by its name; empty if it is not defined
     * @return the operand
     * @throws CompileException if the label of a jump is not defined
     */
    public int resolveOperand(Function<String, Optional<RaspLabel>> labels) {
        if (target == null) {
            return operand;
        }
        return labels.apply(target)
                .orElseThrow(() -> new CompileException("Undefined label: " + target, targetPosition))
                .getAddress();
    }
}
