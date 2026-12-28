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
package net.emustudio.plugins.compiler.ssem;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

public class CompilerChecks {

    public static void checkStartLineDefined(boolean defined, SourceCodePosition pos, int startLine) {
        if (defined) {
            throw new CompileException("Start line is already defined (at line " + startLine + ")!", pos);
        }
    }

    public static void checkLineOutOfBounds(SourceCodePosition pos, long line) {
        if (line < 0 || line > 31) {
            throw new CompileException("Line number is out of bounds <0;31>: " + line, pos);
        }
    }

    public static void checkDuplicateLineDefinition(boolean duplicate, SourceCodePosition pos, int line) {
        if (duplicate) {
            throw new CompileException("Duplicate line definition: " + line, pos);
        }
    }

    public static void checkUnknownInstruction(boolean unknown, SourceCodePosition pos) {
        if (unknown) {
            throw new CompileException("Unrecognized instruction", pos);
        }
    }

    public static void checkOperandOutOfBounds(SourceCodePosition pos, int tokenType, long operand) {
        if (tokenType != SSEMLexer.BNUM && tokenType != SSEMLexer.NUM && (operand < 0 || operand > 31)) {
            throw new CompileException("Operand must be between <0, 31>; it was " + operand, pos);
        }
    }
}
