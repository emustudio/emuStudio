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
package net.emustudio.plugins.compiler.brainduck.ast;

import net.emustudio.plugins.compiler.brainduck.BraincParser;
import net.jcip.annotations.Immutable;

import java.util.Map;

/**
 * Instruction of the program, with its position in the source file.
 */
@Immutable
public class Instruction {
    private static final Map<Integer, Byte> CODES = Map.of(
            BraincParser.HALT, (byte) 0,
            BraincParser.INC, (byte) 1,
            BraincParser.DEC, (byte) 2,
            BraincParser.INCV, (byte) 3,
            BraincParser.DECV, (byte) 4,
            BraincParser.PRINT, (byte) 5,
            BraincParser.LOAD, (byte) 6,
            BraincParser.LOOP, (byte) 7,
            BraincParser.ENDL, (byte) 8
    );

    private final byte code;
    private final int line;
    private final int column;

    /**
     * @param tokenType type of the token of the instruction
     * @param line      line in the source file, from 1
     * @param column    column in the source file, from 0
     */
    public Instruction(int tokenType, int line, int column) {
        Byte code = CODES.get(tokenType);
        if (code == null) {
            throw new IllegalArgumentException("Unknown instruction token: " + tokenType);
        }
        this.code = code;
        this.line = line;
        this.column = column;
    }

    public byte getCode() {
        return code;
    }

    public int getLine() {
        return line;
    }

    public int getColumn() {
        return column;
    }

    @Override
    public String toString() {
        return "Instruction{code=" + code + ", line=" + line + ", column=" + column + "}";
    }
}
