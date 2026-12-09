/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.ast.data.DataAlign;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDB;
import net.emustudio.plugins.compiler.as8080.ast.data.DataIncbin;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDS;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDW;
import net.emustudio.plugins.compiler.as8080.ast.instr.*;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoSet;

import java.util.Objects;

import static net.emustudio.plugins.compiler.as8080.CompileError.valueMustBePositive;
import static net.emustudio.plugins.compiler.as8080.CompileError.valueOutOfBounds;

public class GenerateCodeVisitor extends NodeVisitor {
    private final IntelHEX hex;
    private int expectedBytes;

    public GenerateCodeVisitor(IntelHEX hex) {
        this.hex = Objects.requireNonNull(hex);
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
        node.collectChild(Evaluated.class).ifPresent(size -> {
            if (size.value < 0) {
                error(valueMustBePositive(size));
            } else {
                byte[] initializers = node.initializers();
                hex.add(initializers);
                byte fill = initializers.length == 0 ? 0 : initializers[initializers.length - 1];
                for (int index = initializers.length; index < size.value; index++) {
                    hex.add(fill);
                }
            }
        });
    }

    @Override
    public void visit(DataAlign node) {
        emitPadding(node, node.padding());
    }

    @Override
    public void visit(DataIncbin node) {
        hex.add(node.bytes());
    }

    private void emitPadding(Node node, int count) {
        byte fill = node.getChildrenCount() == 2 ? (byte) ((Evaluated) node.getChild(1)).value : 0;
        for (int i = 0; i < count; i++) {
            hex.add(fill);
        }
    }

    @Override
    public void visit(InstrExpr node) {
        node.eval()
                .ifPresentOrElse(
                        hex::add,
                        () -> error(valueOutOfBounds(node, 0, 7))
                );
        expectedBytes = node.getExprSizeBytes();
        visitChildren(node);
    }

    @Override
    public void visit(InstrNoArgs node) {
        hex.add(node.eval());
    }

    @Override
    public void visit(InstrReg node) {
        hex.add(node.eval());
    }

    @Override
    public void visit(InstrRegExpr node) {
        hex.add(node.eval());
        expectedBytes = 1;
        visitChildren(node);
    }

    @Override
    public void visit(InstrRegPair node) {
        hex.add(node.eval());
    }

    @Override
    public void visit(InstrRegPairExpr node) {
        hex.add(node.eval());
        expectedBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(InstrRegReg node) {
        hex.add(node.eval());
    }

    @Override
    public void visit(PseudoOrg node) {
        node.collectChild(Evaluated.class)
                .ifPresent(e -> {
                    if (e.value < 0) {
                        error(valueMustBePositive(node));
                    } else {
                        hex.setNextAddress(e.value);
                    }
                });
    }

    @Override
    public void visit(PseudoSet node) {
        // Assignments do not emit bytes.
    }

    @Override
    public void visit(Evaluated node) {
        if (expectedBytes == 1) {
            hex.add((byte) (node.value & 0xFF));
        } else if (expectedBytes == 2) {
            byte byte0 = (byte) (node.value & 0xFF);
            byte byte1 = (byte) (node.value >>> 8);

            hex.add(byte0);
            hex.add(byte1);
        }
    }
}
