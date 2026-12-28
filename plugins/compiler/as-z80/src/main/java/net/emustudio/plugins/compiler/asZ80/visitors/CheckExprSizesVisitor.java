/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDB;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDS;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDW;
import net.emustudio.plugins.compiler.asZ80.ast.instr.*;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoMacroArgument;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoOrg;

import static net.emustudio.plugins.compiler.asZ80.CompileError.expressionIsBiggerThanExpected;
import static net.emustudio.plugins.compiler.asZ80.CompileError.jumpOutOfRange;
import static net.emustudio.plugins.compiler.asZ80.CompileError.valueOutOfBounds;

/**
 * Checks proper sizes of evaluated nodes
 */
public class CheckExprSizesVisitor extends NodeVisitor {
    private int expectedBytes;
    private Instr relativeJump; // the current instruction, if it takes a relative address

    @Override
    public void visit(DataDB node) {
        visitItems(node, 1);
    }

    @Override
    public void visit(DataDW node) {
        visitItems(node, 2);
    }

    private void visitItems(Node node, int itemSizeBytes) {
        for (Node item : node.getChildren()) {
            expectedBytes = itemSizeBytes; // an instruction as an item changes it
            item.accept(this);
        }
    }

    @Override
    public void visit(DataDS node) {
        expectedBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(Instr node) {
        relativeJump = node.hasRelativeAddress() ? node : null;
        expectedBytes = relativeJump != null ? 1 : 0;
        visitChildren(node);
        relativeJump = null;
    }

    @Override
    public void visit(InstrCB node) {
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrED node) {
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrXD node) {
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrXDCB node) {
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(PseudoOrg node) {
        expectedBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(PseudoMacroArgument node) {
        node.remove();
    }

    @Override
    public void visit(Evaluated node) {
        if (relativeJump != null && node.isAddress) {
            int distance = node.value - relativeJump.getAddress() - 2;
            if (distance < Byte.MIN_VALUE || distance > Byte.MAX_VALUE) {
                error(jumpOutOfRange(relativeJump, distance));
            }
            return;
        }
        int value = node.value < 0 ? ((~node.value) * 2) : node.value;
        if (expectedBytes > 0) {
            int wasBits = (int) Math.floor(Math.log10(Math.abs(value)) / Math.log10(2)) + 1;
            int wasBytes = (int) Math.ceil(wasBits / 8.0);

            if (wasBytes > expectedBytes) {
                error(expressionIsBiggerThanExpected(node, expectedBytes, wasBytes));
            }
        } else {
            node.getMaxValue().ifPresent(maxValue -> {
                if (value > maxValue) {
                    error(valueOutOfBounds(node, 0, maxValue));
                }
            });
        }
    }
}
