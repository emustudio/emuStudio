/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;

public class InstrRegPair extends Instruction8080 {
    public final static Map<Integer, Integer> regpairs = new HashMap<>();
    private final static Map<Integer, Integer> opcodes = new HashMap<>();

    static {
        opcodes.put(OPCODE_STAX, 2);
        opcodes.put(OPCODE_LDAX, 0xA);
        opcodes.put(OPCODE_PUSH, 0xC5);
        opcodes.put(OPCODE_POP, 0xC1);
        opcodes.put(OPCODE_DAD, 9);
        opcodes.put(OPCODE_INX, 3);
        opcodes.put(OPCODE_DCX, 0xB);

        regpairs.put(REG_B, 0);
        regpairs.put(REG_D, 1);
        regpairs.put(REG_H, 2);
        regpairs.put(REG_PSW, 3);
        regpairs.put(REG_SP, 3);
    }

    public final int regPair;

    public InstrRegPair(SourceCodePosition position, int opcode, int regPair) {
        super(position, opcode);
        this.regPair = regPair;
    }

    public InstrRegPair(Path fileName, Token opcode, Token regPair) {
        this(new SourceCodePosition(fileName, opcode.getLine(), opcode.getCharPositionInLine()), opcode.getType(), regPair.getType());
    }

    @Override
    public byte[] eval() {
        int result = opcodes.get(opcode);
        int rp = regpairs.get(regPair);
        return new byte[]{(byte) ((result | (rp << 4)) & 0xFF)};
    }

    @Override
    protected String toStringShallow() {
        return "InstrRegPair(" + opcode + "," + regPair + ")";
    }

    @Override
    protected Node mkCopy() {
        return new InstrRegPair(position, opcode, regPair);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        InstrRegPair that = (InstrRegPair) o;

        if (opcode != that.opcode) return false;
        return regPair == that.regPair;
    }
}
