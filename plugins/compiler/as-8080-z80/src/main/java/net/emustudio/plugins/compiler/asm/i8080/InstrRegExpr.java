/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;

public class InstrRegExpr extends Instruction8080 {
    public final int reg;

    public InstrRegExpr(SourceCodePosition position, int opcode, int reg) {
        super(position, opcode);
        this.reg = reg;
        // child is expr
    }

    public InstrRegExpr(Path fileName, Token opcode, Token reg) {
        this(new SourceCodePosition(fileName, opcode.getLine(), opcode.getCharPositionInLine()), opcode.getType(), reg.getType());
    }

    @Override
    public int getOperandBytes() {
        return 1;
    }

    @Override
    public byte[] eval() {
        int register = InstrReg.registers.get(reg);
        return new byte[]{(byte) ((6 | (register << 3)) & 0xFF)};
    }

    @Override
    protected String toStringShallow() {
        return "InstrRegExpr(" + opcode + "," + reg + ")";
    }

    @Override
    protected Node mkCopy() {
        return new InstrRegExpr(position, opcode, reg);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        InstrRegExpr that = (InstrRegExpr) o;

        if (opcode != that.opcode) return false;
        return reg == that.reg;
    }
}
