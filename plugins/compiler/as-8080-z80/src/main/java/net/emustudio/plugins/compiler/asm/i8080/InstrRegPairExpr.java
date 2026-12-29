/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;

public class InstrRegPairExpr extends Instruction8080 {
    public final int regPair;

    public InstrRegPairExpr(SourceCodePosition position, int opcode, int regPair) {
        super(position, opcode);
        this.regPair = regPair;
        // child is expr
    }

    public InstrRegPairExpr(Path fileName, Token opcode, Token regPair) {
        this(new SourceCodePosition(fileName, opcode.getLine(), opcode.getCharPositionInLine()), opcode.getType(), regPair.getType());
    }

    @Override
    public int getOperandBytes() {
        return 2;
    }

    @Override
    public byte[] eval() {
        int rp = InstrRegPair.regpairs.get(regPair);
        return new byte[]{(byte) ((1 | (rp << 4)) & 0xFF)};
    }

    @Override
    protected String toStringShallow() {
        return "InstrRegPairExpr(" + opcode + "," + regPair + ")";
    }

    @Override
    protected Node mkCopy() {
        return new InstrRegPairExpr(position, opcode, regPair);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        InstrRegPairExpr that = (InstrRegPairExpr) o;

        if (opcode != that.opcode) return false;
        return regPair == that.regPair;
    }
}
