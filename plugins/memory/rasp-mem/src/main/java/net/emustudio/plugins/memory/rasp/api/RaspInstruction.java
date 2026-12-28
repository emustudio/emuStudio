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
package net.emustudio.plugins.memory.rasp.api;

import java.util.Optional;

/**
 * Instructions of the RASP machine. An instruction takes two cells: the operation code and the operand. Only
 * {@link #HALT} has no operand.
 */
public enum RaspInstruction {
    READ(1, "read", Kind.REGISTER),
    WRITE_CONSTANT(2, "write", Kind.CONSTANT),
    WRITE(3, "write", Kind.REGISTER),
    LOAD_CONSTANT(4, "load", Kind.CONSTANT),
    LOAD(5, "load", Kind.REGISTER),
    STORE(6, "store", Kind.REGISTER),
    ADD_CONSTANT(7, "add", Kind.CONSTANT),
    ADD(8, "add", Kind.REGISTER),
    SUB_CONSTANT(9, "sub", Kind.CONSTANT),
    SUB(10, "sub", Kind.REGISTER),
    MUL_CONSTANT(11, "mul", Kind.CONSTANT),
    MUL(12, "mul", Kind.REGISTER),
    DIV_CONSTANT(13, "div", Kind.CONSTANT),
    DIV(14, "div", Kind.REGISTER),
    JMP(15, "jmp", Kind.ADDRESS),
    JZ(16, "jz", Kind.ADDRESS),
    JGTZ(17, "jgtz", Kind.ADDRESS),
    HALT(18, "halt", Kind.NONE);

    private static final RaspInstruction[] BY_CODE = new RaspInstruction[19];

    static {
        for (RaspInstruction instruction : values()) {
            BY_CODE[instruction.code] = instruction;
        }
    }

    private final int code;
    private final String mnemonic;
    private final Kind kind;

    RaspInstruction(int code, String mnemonic, Kind kind) {
        this.code = code;
        this.mnemonic = mnemonic;
        this.kind = kind;
    }

    /**
     * Finds the instruction with an operation code.
     *
     * @param code operation code
     * @return the instruction; empty if the code is not an operation code
     */
    public static Optional<RaspInstruction> fromCode(int code) {
        return (code > 0 && code < BY_CODE.length) ? Optional.ofNullable(BY_CODE[code]) : Optional.empty();
    }

    public int getCode() {
        return code;
    }

    public String getMnemonic() {
        return mnemonic;
    }

    public Kind getKind() {
        return kind;
    }

    /**
     * Returns the number of cells of the instruction.
     *
     * @return 1 for HALT, 2 otherwise
     */
    public int getLength() {
        return (kind == Kind.NONE) ? 1 : 2;
    }

    /**
     * Writes the instruction like in the source code.
     *
     * @param operand the operand; it is ignored by HALT
     * @return e.g. {@code load =5}, {@code store 2} or {@code jmp 25}
     */
    public String format(int operand) {
        switch (kind) {
            case NONE:
                return mnemonic;
            case CONSTANT:
                return mnemonic + " =" + operand;
            default:
                return mnemonic + " " + operand;
        }
    }

    /**
     * What the operand means.
     */
    public enum Kind {
        /**
         * The operand is a number.
         */
        CONSTANT,
        /**
         * The operand is the address of a register.
         */
        REGISTER,
        /**
         * The operand is the address of the next instruction.
         */
        ADDRESS,
        /**
         * There is no operand.
         */
        NONE
    }
}
