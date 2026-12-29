/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Instruction;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;

public class InstrED extends Instruction {
    private static final Map<Integer, Integer> xmap = new HashMap<>();

    static {
        xmap.put(OPCODE_Z80_IN, 1);
        xmap.put(OPCODE_Z80_OUT, 1);
        xmap.put(OPCODE_Z80_SBC, 1);
        xmap.put(OPCODE_Z80_ADC, 1);
        xmap.put(OPCODE_Z80_LD, 1);
        xmap.put(OPCODE_Z80_NEG, 1);
        xmap.put(OPCODE_Z80_RETN, 1);
        xmap.put(OPCODE_Z80_RETI, 1);
        xmap.put(OPCODE_Z80_IM, 1);
        xmap.put(OPCODE_Z80_RRD, 1);
        xmap.put(OPCODE_Z80_RLD, 1);
        xmap.put(OPCODE_Z80_LDI, 2);
        xmap.put(OPCODE_Z80_LDD, 2);
        xmap.put(OPCODE_Z80_LDIR, 2);
        xmap.put(OPCODE_Z80_LDDR, 2);
        xmap.put(OPCODE_Z80_CPI, 2);
        xmap.put(OPCODE_Z80_CPD, 2);
        xmap.put(OPCODE_Z80_CPIR, 2);
        xmap.put(OPCODE_Z80_CPDR, 2);
        xmap.put(OPCODE_Z80_INI, 2);
        xmap.put(OPCODE_Z80_IND, 2);
        xmap.put(OPCODE_Z80_INIR, 2);
        xmap.put(OPCODE_Z80_INDR, 2);
        xmap.put(OPCODE_Z80_OUTI, 2);
        xmap.put(OPCODE_Z80_OUTD, 2);
        xmap.put(OPCODE_Z80_OTIR, 2);
        xmap.put(OPCODE_Z80_OTDR, 2);
    }

    public final int x;
    public final int y;
    public final int z;

    public InstrED(SourceCodePosition position, int opcode, int y, int z) {
        super(position, opcode);
        this.x = xmap.get(opcode);
        this.y = y;
        this.z = z;

        // possibly child is expr
    }

    public InstrED(Path fileName, Token opcode, int y, int z) {
        this(positionFromToken(fileName, opcode), opcode.getType(), y, z);
    }

    public InstrED(Path fileName, Token opcode, int p, int q, int z) {
        this(fileName, opcode, (p << 1) | q, z);
    }

    @Override
    public byte[] eval() {
        return new byte[]{
                (byte) 0xED,
                (byte) (((x << 6) | (y << 3) | (z & 7)) & 0xFF)
        };
    }

    @Override
    protected Node mkCopy() {
        return new InstrED(position, opcode, y, z);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        InstrED instr = (InstrED) o;
        return opcode == instr.opcode && x == instr.x && y == instr.y && z == instr.z;
    }

    @Override
    protected String toStringShallow() {
        return "InstrED(" + opcode + ",  x=" + x + ", y=" + y + ", z=" + z + ")";
    }

}
