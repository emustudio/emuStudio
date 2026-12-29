/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.CompileError;
import net.emustudio.plugins.compiler.asm.ast.Instruction;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

import static net.emustudio.plugins.compiler.asm.AsmParser.OPCODE_Z80_RST;

public class Instr extends Instruction {
    private static final Set<Integer> RST_ADDRESSES = Set.of(0, 0x8, 0x10, 0x18, 0x20, 0x28, 0x30, 0x38);

    public final int x;
    public final int z;
    private int y;

    public Instr(SourceCodePosition position, int opcode, int x, int y, int z) {
        super(position, opcode);
        this.x = x;
        this.y = y;
        this.z = z;

        // children might be expr in the same order as when compiled
    }

    public Instr(Path fileName, Token opcode, int x, int y, int z) {
        this(positionFromToken(fileName, opcode), opcode.getType(), x, y, z);
    }

    public Instr(Path fileName, Token opcode, int x, int q, int p, int z) {
        this(positionFromToken(fileName, opcode), opcode.getType(), x, (p << 1) | q, z);
    }

    @Override
    public byte[] eval() {
        return new byte[]{(byte) (((x << 6) | (y << 3) | (z & 7)) & 0xFF)};
    }

    @Override
    public boolean hasRelativeAddress() {
        // DJNZ, JR, JR cc
        return (x == 0 && z == 0 && y >= 2 && y <= 7);
    }

    @Override
    public boolean hasOpcodeOperand() {
        return opcode == OPCODE_Z80_RST;
    }

    @Override
    public Optional<CompileError> encodeOpcodeOperand(Integer value) {
        if (value == null || !RST_ADDRESSES.contains(value)) {
            return Optional.of(CompileError.valueOutOfBounds(this, RST_ADDRESSES));
        }
        y = value / 8;
        return Optional.empty();
    }

    @Override
    protected Node mkCopy() {
        return new Instr(position, opcode, x, y, z);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        Instr instr = (Instr) o;
        return opcode == instr.opcode && x == instr.x && y == instr.y && z == instr.z;
    }

    @Override
    protected String toStringShallow() {
        return "Instr(" + opcode + ",  x=" + x + ", y=" + y + ", z=" + z + ")";
    }
}
