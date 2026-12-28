/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.instr;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;
import net.emustudio.plugins.compiler.as8080.visitors.NodeVisitor;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static net.emustudio.plugins.compiler.as8080.As8080Parser.*;

public class InstrNoArgs extends Node {
    private final static Map<Integer, Integer> opcodes = new HashMap<>();

    static {
        opcodes.put(OPCODE_STC, 0x37);
        opcodes.put(OPCODE_CMC, 0x3F);
        opcodes.put(OPCODE_CMA, 0x2F);
        opcodes.put(OPCODE_DAA, 0x27);
        opcodes.put(OPCODE_NOP, 0);
        opcodes.put(OPCODE_RLC, 7);
        opcodes.put(OPCODE_RRC, 0xF);
        opcodes.put(OPCODE_RAL, 0x17);
        opcodes.put(OPCODE_RAR, 0x1F);
        opcodes.put(OPCODE_XCHG, 0xEB);
        opcodes.put(OPCODE_XTHL, 0xE3);
        opcodes.put(OPCODE_SPHL, 0xF9);
        opcodes.put(OPCODE_PCHL, 0xE9);
        opcodes.put(OPCODE_RET, 0xC9);
        opcodes.put(OPCODE_RC, 0xD8);
        opcodes.put(OPCODE_RNC, 0xD0);
        opcodes.put(OPCODE_RZ, 0xC8);
        opcodes.put(OPCODE_RNZ, 0xC0);
        opcodes.put(OPCODE_RM, 0xF8);
        opcodes.put(OPCODE_RP, 0xF0);
        opcodes.put(OPCODE_RPE, 0xE8);
        opcodes.put(OPCODE_RPO, 0xE0);
        opcodes.put(OPCODE_EI, 0xFB);
        opcodes.put(OPCODE_DI, 0xF3);
        opcodes.put(OPCODE_HLT, 0x76);
    }

    public final int opcode;

    public InstrNoArgs(SourceCodePosition position, int opcode) {
        super(position);
        this.opcode = opcode;
    }

    public InstrNoArgs(Path fileName, Token opcode) {
        this(new SourceCodePosition(fileName, opcode.getLine(), opcode.getCharPositionInLine()), opcode.getType());
    }

    public byte eval() {
        return (byte) (opcodes.get(opcode) & 0xFF);
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        if (visitor instanceof NodeVisitor) {
            ((NodeVisitor) visitor).visit(this);
        } else {
            visitor.visit(this);
        }
    }

    @Override
    protected String toStringShallow() {
        return "InstrNoArgs(" + opcode + ")";
    }

    @Override
    protected Node mkCopy() {
        return new InstrNoArgs(position, opcode);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        InstrNoArgs that = (InstrNoArgs) o;
        return opcode == that.opcode;
    }
}
