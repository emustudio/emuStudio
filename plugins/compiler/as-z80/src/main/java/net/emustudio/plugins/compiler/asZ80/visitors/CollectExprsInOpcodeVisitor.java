/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.plugins.compiler.asZ80.output.ProgramImage;
import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.instr.Instr;
import net.emustudio.plugins.compiler.asZ80.ast.instr.InstrCB;
import net.emustudio.plugins.compiler.asZ80.ast.instr.InstrXDCB;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoVar;

import java.util.Set;

import static net.emustudio.plugins.compiler.asZ80.AsZ80Parser.*;
import static net.emustudio.plugins.compiler.asZ80.CompileError.valueOutOfBounds;

public class CollectExprsInOpcodeVisitor extends NodeVisitor {
    private final static Set<Integer> allowedRstValues = Set.of(
            0, 0x8, 0x10, 0x18, 0x20, 0x28, 0x30, 0x38
    );
    private final ProgramImage image;

    public CollectExprsInOpcodeVisitor() {
        this(null);
    }

    public CollectExprsInOpcodeVisitor(ProgramImage image) {
        this.image = image;
    }

    @Override
    public void visit(Instr node) {
        if (node.opcode == OPCODE_RST) {
            node
                    .collectChild(Evaluated.class)
                    .map(this::extractOpcodeOperand)
                    .filter(allowedRstValues::contains)
                    .map(v -> v / 8)
                    .ifPresentOrElse(node::setY, () -> error(valueOutOfBounds(node, allowedRstValues)));
        }
    }

    @Override
    public void visit(InstrCB node) {
        // SET, RES, BIT
        switch (node.opcode) {
            case OPCODE_SET:
            case OPCODE_RES:
            case OPCODE_BIT:
                node
                        .collectChild(Evaluated.class)
                        .map(this::extractOpcodeOperand)
                        .ifPresent(node::setY);
        }
    }

    @Override
    public void visit(InstrXDCB node) {
        // SET, RES, BIT
        switch (node.opcode) {
            case OPCODE_SET:
            case OPCODE_RES:
            case OPCODE_BIT:
                node
                        .collectChild(Evaluated.class)
                        .map(this::extractOpcodeOperand)
                        .ifPresent(node::setY);
        }
    }

    @Override
    public void visit(PseudoVar node) {
        // remove useless VAR node before it gets evaluated in code generator...
        node.remove();
    }

    private int extractOpcodeOperand(Evaluated operand) {
        if (image != null) {
            image.requireInvariant(operand.relocation, operand.position, "opcode operand");
        }
        operand.remove();
        return operand.value;
    }
}
