/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.visitors.NodeVisitor;

import java.util.List;

/**
 * One instruction as parsed from the source. Its operands retain expressions and size
 * qualifiers until code generation resolves them into an encoding.
 */
public final class Instruction extends Node {
    /**
     * Uppercase mnemonic used for instruction selection.
     */
    public final String mnemonic;
    /**
     * Uppercase instruction prefixes in source order. A segment override is the name of the segment register.
     */
    public final List<String> prefixes;
    /**
     * Operands in source order, with the destination first where applicable.
     */
    public final List<Operand> operands;

    /**
     * Creates an instruction node.
     *
     * @param position position of the first prefix or mnemonic
     * @param mnemonic normalized instruction name
     * @param prefixes normalized prefixes in source order
     * @param operands operands in source order
     */
    public Instruction(SourceCodePosition position, String mnemonic, List<String> prefixes, List<Operand> operands) {
        super(position);
        this.mnemonic = mnemonic;
        this.prefixes = prefixes;
        this.operands = operands;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }

    /**
     * 8086 registers with the size and bit pattern used by the instruction encoder.
     */
    public enum Register {
        AL(1, 0), CL(1, 1), DL(1, 2), BL(1, 3), AH(1, 4), CH(1, 5), DH(1, 6), BH(1, 7),
        AX(2, 0), CX(2, 1), DX(2, 2), BX(2, 3), SP(2, 4), BP(2, 5), SI(2, 6), DI(2, 7),
        ES(2, 0), CS(2, 1), SS(2, 2), DS(2, 3);

        /**
         * Width in bytes.
         */
        public final int width;
        /**
         * Register field value within its register class.
         */
        public final int code;

        Register(int width, int code) {
            this.width = width;
            this.code = code;
        }

        /**
         * Determines which encoding rules apply to the register.
         *
         * @return whether the register is a segment register
         */
        public boolean segment() {
            return ordinal() >= ES.ordinal();
        }
    }

    /**
     * Explicit jump or call distance, or {@link #DEFAULT} to let the instruction select it.
     */
    public enum Distance {DEFAULT, SHORT, NEAR, FAR}

    /**
     * A register, immediate expression, memory reference, or segment:offset destination.
     * Separate size and distance qualifiers let the encoder check the form without changing
     * the underlying expression.
     */
    public static final class Operand {
        /**
         * Explicit size in bytes, or zero for an unqualified operand.
         */
        public final int width;
        /**
         * Transfer distance qualifier.
         */
        public final Distance distance;
        /**
         * Memory segment override, or {@code null} to use the operand's default segment.
         */
        public final Register segment;
        /**
         * Register for a register operand, otherwise {@code null}.
         */
        public final Register register;
        /**
         * Immediate, displacement, or far segment expression. Register operands have no expression.
         */
        public final Expression expression;
        /**
         * Offset for a segment:offset destination, otherwise {@code null}.
         */
        public final Expression farOffset;
        /**
         * Registers inside brackets. A direct address has an empty list and an unbracketed operand has {@code null}.
         */
        public final List<Register> addressRegisters;

        /**
         * Creates a parsed operand. Registers inside brackets are ordered for effective-address matching.
         *
         * @param width            explicit operand width in bytes, or zero
         * @param distance         transfer distance qualifier
         * @param segment          optional segment override
         * @param register         optional register operand
         * @param expression       immediate, displacement, or far segment expression
         * @param farOffset        optional offset in a segment:offset operand
         * @param addressRegisters registers in brackets, or {@code null} when no brackets appear
         */
        public Operand(int width, Distance distance, Register segment, Register register,
                       Expression expression, Expression farOffset, List<Register> addressRegisters) {
            this.width = width;
            this.distance = distance;
            this.segment = segment;
            this.register = register;
            this.expression = expression;
            this.farOffset = farOffset;
            this.addressRegisters = addressRegisters;
        }
    }
}
