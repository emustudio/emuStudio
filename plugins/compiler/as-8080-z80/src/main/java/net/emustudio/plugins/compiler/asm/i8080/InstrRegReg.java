/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;

public class InstrRegReg extends Instruction8080 {
    public final int srcReg;
    public final int dstReg;

    public InstrRegReg(SourceCodePosition position, int opcode, int dst, int src) {
        super(position, opcode);
        this.srcReg = src;
        this.dstReg = dst;
    }

    public InstrRegReg(Path fileName, Token opcode, Token dst, Token src) {
        this(new SourceCodePosition(fileName, opcode.getLine(), opcode.getCharPositionInLine()), opcode.getType(), dst.getType(), src.getType());
    }

    @Override
    public byte[] eval() {
        int srcRegister = InstrReg.registers.get(srcReg);
        int dstRegister = InstrReg.registers.get(dstReg);
        return new byte[]{(byte) ((0x40 | (dstRegister << 3) | (srcRegister)) & 0xFF)}; // TODO: mov M, M == HLT
    }

    @Override
    protected String toStringShallow() {
        return "InstrRegReg(" + opcode + "," + dstReg + "," + srcReg + ")";
    }

    @Override
    protected Node mkCopy() {
        return new InstrRegReg(position, opcode, dstReg, srcReg);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        InstrRegReg that = (InstrRegReg) o;

        if (opcode != that.opcode) return false;
        if (srcReg != that.srcReg) return false;
        return dstReg == that.dstReg;
    }
}
