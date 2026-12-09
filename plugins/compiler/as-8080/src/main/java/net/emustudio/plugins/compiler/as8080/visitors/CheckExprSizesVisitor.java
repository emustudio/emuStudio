/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.ast.data.DataAlign;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDB;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDS;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDW;
import net.emustudio.plugins.compiler.as8080.ast.instr.InstrExpr;
import net.emustudio.plugins.compiler.as8080.ast.instr.InstrRegExpr;
import net.emustudio.plugins.compiler.as8080.ast.instr.InstrRegPairExpr;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoMacroArgument;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoSet;

import static net.emustudio.plugins.compiler.as8080.CompileError.expressionIsBiggerThanExpected;
import static net.emustudio.plugins.compiler.as8080.CompileError.valueOutOfBounds;

/**
 * Checks proper sizes of evaluated nodes
 */
public class CheckExprSizesVisitor extends NodeVisitor {
    private int expectedBytes;

    @Override
    public void visit(DataDB node) {
        for (Node operand : node.getChildren()) {
            expectedBytes = 1;
            operand.accept(this);
        }
    }

    @Override
    public void visit(DataDW node) {
        expectedBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(DataDS node) {
        node.collectChild(Evaluated.class).filter(size -> size.value > 0x10000)
                .ifPresent(size -> error(valueOutOfBounds(size, 0, 0x10000)));
    }

    @Override
    public void visit(DataAlign node) {
        // Layout validates the span and fill independently.
    }

    @Override
    public void visit(InstrExpr node) {
        expectedBytes = node.getExprSizeBytes();
        if (expectedBytes == 1 && node.getChildrenCount() > 1) {
            error(expressionIsBiggerThanExpected(node, expectedBytes, node.getChildrenCount()));
        }
        visitChildren(node);
    }

    @Override
    public void visit(InstrRegExpr node) {
        expectedBytes = 1;
        if (node.getChildrenCount() > 1) {
            error(expressionIsBiggerThanExpected(node, expectedBytes, node.getChildrenCount()));
        }
        visitChildren(node);
    }

    @Override
    public void visit(InstrRegPairExpr node) {
        expectedBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(PseudoOrg node) {
        node.collectChild(Evaluated.class).filter(origin -> origin.value < 0 || origin.value > 0xFFFF)
                .ifPresent(origin -> error(valueOutOfBounds(node, 0, 0xFFFF)));
    }

    @Override
    public void visit(PseudoSet node) {
        // Assignments have no instruction or data operand width.
    }

    @Override
    public void visit(PseudoMacroArgument node) {
        node.remove();
    }

    @Override
    public void visit(Evaluated node) {
        if (expectedBytes > 0) {
            int value = node.value < 0 ? ((~node.value) * 2) : node.value;

            int wasBits = (int) Math.floor(Math.log10(Math.abs(value)) / Math.log10(2)) + 1;
            int wasBytes = (int) Math.ceil(wasBits / 8.0);

            if (wasBytes > expectedBytes) {
                error(expressionIsBiggerThanExpected(node, expectedBytes, wasBytes));
            }
        }
    }
}
