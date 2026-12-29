/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
