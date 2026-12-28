/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.plugins.compiler.asm.ProgramImage;
import net.emustudio.plugins.compiler.asm.ast.Evaluated;
import net.emustudio.plugins.compiler.asm.ast.Instruction;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoVar;

public class CollectExprsInOpcodeVisitor extends NodeVisitor {
    private final ProgramImage image;

    public CollectExprsInOpcodeVisitor() {
        this(null);
    }

    public CollectExprsInOpcodeVisitor(ProgramImage image) {
        this.image = image;
    }

    @Override
    public void visit(Instruction node) {
        if (node.hasOpcodeOperand()) {
            Integer value = node.collectChild(Evaluated.class).map(this::extractOpcodeOperand).orElse(null);
            node.encodeOpcodeOperand(value).ifPresent(this::error);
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
