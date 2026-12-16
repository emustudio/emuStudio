/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.plugins.compiler.asZ80.output.ProgramImage;
import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataAlign;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDB;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDS;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDW;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoMacroArgument;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoVar;
import net.emustudio.plugins.compiler.asZ80.ast.instr.*;

import static net.emustudio.plugins.compiler.asZ80.CompileError.expressionIsBiggerThanExpected;
import static net.emustudio.plugins.compiler.asZ80.CompileError.valueOutOfBounds;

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
    public void visit(Instr node) {
        boolean oldIsRelative = isRelative;
        isRelative = node.hasRelativeAddress();
        currentAddress = node.getAddress();

        expectedBytes = isRelative ? 1 : 0;
        visitChildren(node);
        isRelative = oldIsRelative;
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
        int value;
        if (isRelative && node.isAddress) {
            value = (node.value - currentAddress - 2);
        } else {
            value = node.value < 0 ? ((~node.value) * 2) : node.value;
        }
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
        boolean address = node.relocation.isAddress();
        if (!address) {
            image.requireInvariant(node.relocation, node.position, "relative operand");
        }
        int value = address ? node.value - currentAddress - 2 : node.value;
        int maximum = address ? 127 : 255;
        if (value < -128 || value > maximum) {
            error(valueOutOfBounds(node, -128, maximum));
        }
    }
}
