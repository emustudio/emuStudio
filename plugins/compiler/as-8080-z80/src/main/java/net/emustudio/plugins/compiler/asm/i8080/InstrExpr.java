/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.CompileError;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.*;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;

public class InstrExpr extends Instruction8080 {
    private static final int MAX_VECTOR = 7;
    private final static Set<Integer> twoBytes = new HashSet<>();
    private final static Map<Integer, Integer> opcodes = new HashMap<>();

    static {
        twoBytes.add(OPCODE_ADI);
        twoBytes.add(OPCODE_ACI);
        twoBytes.add(OPCODE_SUI);
        twoBytes.add(OPCODE_SBI);
        twoBytes.add(OPCODE_ANI);
        twoBytes.add(OPCODE_ORI);
        twoBytes.add(OPCODE_XRI);
        twoBytes.add(OPCODE_CPI);
        twoBytes.add(OPCODE_IN);
        twoBytes.add(OPCODE_OUT);

        opcodes.put(OPCODE_LDA, 0x3A);
        opcodes.put(OPCODE_STA, 0x32);
        opcodes.put(OPCODE_LHLD, 0x2A);
        opcodes.put(OPCODE_SHLD, 0x22);
        opcodes.put(OPCODE_ADI, 0xC6);
        opcodes.put(OPCODE_ACI, 0xCE);
        opcodes.put(OPCODE_SUI, 0xD6);
        opcodes.put(OPCODE_SBI, 0xDE);
        opcodes.put(OPCODE_ANI, 0xE6);
        opcodes.put(OPCODE_ORI, 0xF6);
        opcodes.put(OPCODE_XRI, 0xEE);
        opcodes.put(OPCODE_CPI, 0xFE);
        opcodes.put(OPCODE_JMP, 0xC3);
        opcodes.put(OPCODE_JC, 0xDA);
        opcodes.put(OPCODE_JNC, 0xD2);
        opcodes.put(OPCODE_JZ, 0xCA);
        opcodes.put(OPCODE_JNZ, 0xC2);
        opcodes.put(OPCODE_JM, 0xFA);
        opcodes.put(OPCODE_JP, 0xF2);
        opcodes.put(OPCODE_JPE, 0xEA);
        opcodes.put(OPCODE_JPO, 0xE2);
        opcodes.put(OPCODE_CALL, 0xCD);
        opcodes.put(OPCODE_CC, 0xDC);
        opcodes.put(OPCODE_CZ, 0xCC);
        opcodes.put(OPCODE_CNC, 0xD4);
        opcodes.put(OPCODE_CNZ, 0xC4);
        opcodes.put(OPCODE_CM, 0xFC);
        opcodes.put(OPCODE_CP, 0xF4);
        opcodes.put(OPCODE_CPE, 0xEC);
        opcodes.put(OPCODE_CPO, 0xE4);
        opcodes.put(OPCODE_IN, 0xDB);
        opcodes.put(OPCODE_OUT, 0xD3);
        opcodes.put(OPCODE_RST, 0xC7);
    }


    private int vector; // operand of RST

    public InstrExpr(SourceCodePosition position, int opcode) {
        super(position, opcode);
        // child is expr
    }

    public InstrExpr(Path fileName, Token opcode) {
        this(new SourceCodePosition(fileName, opcode.getLine(), opcode.getCharPositionInLine()), opcode.getType());
    }

    @Override
    public int getOperandBytes() {
        if (opcode == OPCODE_RST) {
            return 0;
        } else if (twoBytes.contains(opcode)) {
            return 1;
        }
        return 2; // address
    }

    @Override
    public byte[] eval() {
        return new byte[]{(byte) (opcodes.get(opcode) | (vector << 3))};
    }

    @Override
    public boolean hasOpcodeOperand() {
        return opcode == OPCODE_RST;
    }

    @Override
    public Optional<CompileError> encodeOpcodeOperand(Integer value) {
        if (value == null || value < 0 || value > MAX_VECTOR) {
            return Optional.of(CompileError.valueOutOfBounds(this, 0, MAX_VECTOR));
        }
        vector = value;
        return Optional.empty();
    }

    @Override
    protected String toStringShallow() {
        return "InstrExpr(" + opcode + ")";
    }

    @Override
    protected Node mkCopy() {
        InstrExpr copy = new InstrExpr(position, opcode);
        copy.vector = vector;
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        InstrExpr instrExpr = (InstrExpr) o;
        return opcode == instrExpr.opcode && vector == instrExpr.vector;
    }
}
