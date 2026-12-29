/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.plugins.compiler.asm.ProgramImage;
import net.emustudio.plugins.compiler.asm.ast.Evaluated;
import net.emustudio.plugins.compiler.asm.ast.Instruction;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.data.DataAlign;
import net.emustudio.plugins.compiler.asm.ast.data.DataDB;
import net.emustudio.plugins.compiler.asm.ast.data.DataDS;
import net.emustudio.plugins.compiler.asm.ast.data.DataDW;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoMacroArgument;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoVar;

import static net.emustudio.plugins.compiler.asm.CompileError.expressionIsBiggerThanExpected;
import static net.emustudio.plugins.compiler.asm.CompileError.jumpOutOfRange;
import static net.emustudio.plugins.compiler.asm.CompileError.valueOutOfBounds;

/**
 * Checks proper sizes of evaluated nodes
 */
public class CheckExprSizesVisitor extends NodeVisitor {
    private final ProgramImage image;
    private int expectedBytes;
    private boolean isRelative; // if we should treat Evaluated value as "relative address"
    private int currentAddress; // for computing relative address

    public CheckExprSizesVisitor() {
        this(null);
    }

    public CheckExprSizesVisitor(ProgramImage image) {
        this.image = image;
    }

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
    public void visit(Instruction node) {
        boolean oldIsRelative = isRelative;
        isRelative = node.hasRelativeAddress();
        currentAddress = node.getAddress();

        expectedBytes = isRelative ? 1 : node.getOperandBytes();
        if (node.getOperandBytes() == 1 && node.getChildrenCount() > 1) {
            error(expressionIsBiggerThanExpected(node, 1, node.getChildrenCount()));
        }
        visitChildren(node);
        isRelative = oldIsRelative;
    }

    @Override
    public void visit(PseudoOrg node) {
        node.collectChild(Evaluated.class).filter(origin -> origin.value < 0 || origin.value > 0xFFFF)
                .ifPresent(origin -> error(valueOutOfBounds(node, 0, 0xFFFF)));
    }

    @Override
    public void visit(PseudoVar node) {
        // Assignments have no instruction or data operand width.
    }

    @Override
    public void visit(PseudoMacroArgument node) {
        node.remove();
    }

    @Override
    public void visit(Evaluated node) {
        if (isRelative && image != null && image.isPrl()) {
            checkPrlDisplacement(node);
            return;
        }
        if (isRelative && node.isAddress) {
            checkJumpDistance(node);
            return;
        }
        if (node.getMinValue() != null) {
            if (node.value < node.getMinValue() || node.value > node.getMaxValue()) {
                error(valueOutOfBounds(node, node.getMinValue(), node.getMaxValue()));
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
            Integer maxValue = node.getMaxValue();
            if (maxValue != null) {
                if (value > maxValue) {
                    error(valueOutOfBounds(node, 0, maxValue));
                }
            }
        }
    }

    private void checkPrlDisplacement(Evaluated node) {
        if (node.relocation.isAddress()) {
            checkJumpDistance(node);
            return;
        }
        image.requireInvariant(node.relocation, node.position, "relative operand");
        if (node.value < Byte.MIN_VALUE || node.value > 0xFF) {
            error(valueOutOfBounds(node, Byte.MIN_VALUE, 0xFF));
        }
    }

    private void checkJumpDistance(Evaluated target) {
        int distance = target.value - currentAddress - 2;
        if (distance < Byte.MIN_VALUE || distance > Byte.MAX_VALUE) {
            error(jumpOutOfRange(target, distance));
        }
    }
}
