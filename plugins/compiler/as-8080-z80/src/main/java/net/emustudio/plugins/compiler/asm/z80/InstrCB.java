/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.CompileError;
import net.emustudio.plugins.compiler.asm.ast.Instruction;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;

public class InstrCB extends Instruction {
    private static final Map<Integer, Integer> xmap = new HashMap<>();

    static {
        xmap.put(OPCODE_Z80_RLC, 0);
        xmap.put(OPCODE_Z80_RRC, 0);
        xmap.put(OPCODE_Z80_RL, 0);
        xmap.put(OPCODE_Z80_RR, 0);
        xmap.put(OPCODE_Z80_SLA, 0);
        xmap.put(OPCODE_Z80_SRA, 0);
        xmap.put(OPCODE_Z80_SLL, 0);
        xmap.put(OPCODE_Z80_SRL, 0);
        xmap.put(OPCODE_Z80_BIT, 1);
        xmap.put(OPCODE_Z80_RES, 2);
        xmap.put(OPCODE_Z80_SET, 3);
    }

    public final int x;
    public final int z;
    private int y;

    public InstrCB(SourceCodePosition position, int opcode, int y, int z) {
        super(position, opcode);
        this.x = xmap.get(opcode);
        this.y = y;
        this.z = z;

        // possibly a child is expr: if so, then it's new y
    }

    public InstrCB(Path fileName, Token opcode, int y, int z) {
        this(positionFromToken(fileName, opcode), opcode.getType(), y, z);
    }

    @Override
    public boolean hasOpcodeOperand() {
        return x > 0; // BIT, RES, SET
    }

    @Override
    public Optional<CompileError> encodeOpcodeOperand(Integer value) {
        if (value != null) {
            y = value;
        }
        return Optional.empty();
    }

    @Override
    public byte[] eval() {
        return new byte[]{
                (byte) 0xCB,
                (byte) (((x << 6) | (y << 3) | (z & 7)) & 0xFF)
        };
    }

    @Override
    protected Node mkCopy() {
        return new InstrCB(position, opcode, y, z);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        InstrCB instr = (InstrCB) o;
        return opcode == instr.opcode && x == instr.x && y == instr.y && z == instr.z;
    }

    @Override
    protected String toStringShallow() {
        return "InstrCB(" + opcode + ",  x=" + x + ", y=" + y + ", z=" + z + ")";
    }

}
