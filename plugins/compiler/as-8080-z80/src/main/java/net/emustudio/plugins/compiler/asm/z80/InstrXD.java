/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Instruction;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;

public class InstrXD extends Instruction {
    public final int prefix;
    public final int x;
    public final int y;
    public final int z;

    public InstrXD(SourceCodePosition position, int opcode, int prefix, int x, int y, int z) {
        super(position, opcode);
        this.prefix = prefix;
        this.x = x;
        this.y = y;
        this.z = z;

        // 1. child is maybe expr (II+d) or N
        // 2. child is maybe N if (II+d) is defined
    }

    public InstrXD(Path fileName, Token opcode, int prefix, int x, int y, int z) {
        this(positionFromToken(fileName, opcode), opcode.getType(), prefix, x, y, z);
    }

    public InstrXD(Path fileName, Token opcode, int prefix, int x, int q, int p, int z) {
        this(positionFromToken(fileName, opcode), opcode.getType(), prefix, x, (p << 1) | q, z);
    }

    @Override
    public byte[] eval() {
        return new byte[]{
                (byte) prefix,
                (byte) (((x << 6) | (y << 3) | (z & 7)) & 0xFF)
        };
    }

    @Override
    protected Node mkCopy() {
        return new InstrXD(position, opcode, prefix, x, y, z);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        InstrXD instr = (InstrXD) o;
        return opcode == instr.opcode && prefix == instr.prefix && x == instr.x && y == instr.y && z == instr.z;
    }

    @Override
    protected String toStringShallow() {
        return "InstrXD(" + opcode + ", prefix=" + prefix + ", x=" + x + ", y=" + y + ", z=" + z + ")";
    }

}
