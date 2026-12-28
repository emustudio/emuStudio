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
package net.emustudio.plugins.memory.ram.api;

import net.jcip.annotations.Immutable;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * An instruction of the RAM machine. It is the type of a memory cell.
 * <p>
 * A jump has a label. HALT has nothing. Other instructions have an operand: a constant (direction {@code =}), a register
 * number (no direction), or a register with the number of a register (direction {@code *}).
 */
@Immutable
public final class RamInstruction {
    private final Opcode opcode;
    private final Direction direction;
    private final RamValue operand;
    private final RamLabel label;

    private RamInstruction(Opcode opcode, Direction direction, RamValue operand, RamLabel label) {
        this.opcode = opcode;
        this.direction = direction;
        this.operand = operand;
        this.label = label;
    }

    /**
     * Creates an instruction with an operand.
     *
     * @param opcode    any opcode except jumps and HALT
     * @param direction how the operand is used
     * @param operand   a constant, or a register number
     * @return the instruction
     * @throws IllegalArgumentException if the instruction does not take an operand, or the operand is not valid
     */
    public static RamInstruction of(Opcode opcode, Direction direction, RamValue operand) {
        Objects.requireNonNull(direction);
        Objects.requireNonNull(operand);
        if (opcode.isJump() || opcode == Opcode.HALT) {
            throw new IllegalArgumentException(opcode + " does not take an operand");
        }
        if (direction == Direction.CONSTANT) {
            if (opcode == Opcode.READ || opcode == Opcode.STORE) {
                throw new IllegalArgumentException(opcode + " does not take a constant");
            }
        } else if (operand.getType() != RamValue.Type.NUMBER || operand.getNumber() < 0) {
            throw new IllegalArgumentException("Register number must be a non-negative number: " + operand);
        }
        return new RamInstruction(opcode, direction, operand, null);
    }

    /**
     * Creates a jump.
     *
     * @param opcode JMP, JZ or JGTZ
     * @param label  where to jump
     * @return the instruction
     * @throws IllegalArgumentException if the opcode is not a jump
     */
    public static RamInstruction jump(Opcode opcode, RamLabel label) {
        Objects.requireNonNull(label);
        if (!opcode.isJump()) {
            throw new IllegalArgumentException(opcode + " is not a jump");
        }
        return new RamInstruction(opcode, Direction.DIRECT, null, label);
    }

    public static RamInstruction halt() {
        return new RamInstruction(Opcode.HALT, Direction.DIRECT, null, null);
    }

    public Opcode getOpcode() {
        return opcode;
    }

    public Direction getDirection() {
        return direction;
    }

    /**
     * Returns the operand.
     *
     * @return the operand; empty for jumps and HALT
     */
    public Optional<RamValue> getOperand() {
        return Optional.ofNullable(operand);
    }

    /**
     * Returns the target of a jump.
     *
     * @return the label; empty if the instruction is not a jump
     */
    public Optional<RamLabel> getLabel() {
        return Optional.ofNullable(label);
    }

    /**
     * Returns the instruction as in the source code, e.g. {@code load =5}, {@code store *2} or {@code jmp loop}.
     *
     * @return the text of the instruction
     */
    @Override
    public String toString() {
        String mnemonic = opcode.name().toLowerCase(Locale.ROOT);
        if (label != null) {
            return mnemonic + " " + label.getName();
        }
        if (operand != null) {
            return mnemonic + " " + direction.value() + operand;
        }
        return mnemonic;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        RamInstruction that = (RamInstruction) o;
        return opcode == that.opcode && direction == that.direction
                && Objects.equals(operand, that.operand) && Objects.equals(label, that.label);
    }

    @Override
    public int hashCode() {
        return Objects.hash(opcode, direction, operand, label);
    }

    public enum Opcode {
        READ, WRITE, LOAD, STORE, ADD, SUB, MUL, DIV, JMP, JZ, JGTZ, HALT;

        public boolean isJump() {
            return this == JMP || this == JZ || this == JGTZ;
        }
    }

    public enum Direction {
        CONSTANT("="), DIRECT(""), INDIRECT("*");

        private final String value;

        Direction(String value) {
            this.value = value;
        }

        /**
         * Returns the sign of the direction in the source code.
         *
         * @return "=", "" or "*"
         */
        public String value() {
            return value;
        }
    }
}
