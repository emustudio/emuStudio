/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.CompileError;
import net.emustudio.plugins.compiler.asm.visitors.NodeVisitor;

import java.util.Optional;

/**
 * Instruction of any dialect. Its children are operands in the same order as in the machine code.
 */
public abstract class Instruction extends Node {
    public final int opcode;

    protected Instruction(SourceCodePosition position, int opcode) {
        super(position);
        this.opcode = opcode;
    }

    /**
     * Returns the machine code without the bytes of operands.
     */
    public abstract byte[] eval();

    /**
     * Returns the number of bytes at the end of {@link #eval()} which belong after the operands.
     */
    public int getTrailingBytes() {
        return 0;
    }

    /**
     * Returns the size of an operand in bytes; 0 if each operand knows its own size.
     */
    public int getOperandBytes() {
        return 0;
    }

    /**
     * Returns the size in bytes without the operands which {@link #getOperandBytes()} describes.
     */
    public int getFixedBytes() {
        return Optional.ofNullable(getSizeBytes()).orElse(0);
    }

    /**
     * Returns true if the operand is a distance from the next instruction.
     */
    public boolean hasRelativeAddress() {
        return false;
    }

    /**
     * Returns true if the first operand is a part of the opcode.
     */
    public boolean hasOpcodeOperand() {
        return false;
    }

    /**
     * Encodes the operand to the opcode.
     *
     * @param value value of the operand; null if it is missing
     * @return error if the instruction cannot have such an operand
     */
    public Optional<CompileError> encodeOpcodeOperand(Integer value) {
        return Optional.empty();
    }

    @Override
    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }
}
