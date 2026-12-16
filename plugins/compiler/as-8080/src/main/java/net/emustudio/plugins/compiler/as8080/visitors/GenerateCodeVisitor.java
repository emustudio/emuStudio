/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.plugins.compiler.as8080.output.ProgramImage;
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
    private final ProgramImage image;
    private int loadAddress;
    private int logicalAddress;
    private int expectedBytes;

    public GenerateCodeVisitor(ProgramImage image) {
        this.image = Objects.requireNonNull(image);
    }

    void moveTo(int loadAddress, int logicalAddress) {
        this.loadAddress = loadAddress;
        this.logicalAddress = logicalAddress;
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
                if (node.hasRelocatableInitializers()) {
                    emitRelocatableStorage(node, size.value, initializers);
                    return;
                }
                emit(initializers);
                byte fill = initializers.length == 0 ? 0 : initializers[initializers.length - 1];
                for (int index = initializers.length; index < size.value; index++) {
                    emit(fill);
                }
            }
        });
    }

    private void emitRelocatableStorage(DataDS node, int size, byte[] initializers) {
        for (int index = 0; index < size; index++) {
            int initializer = Math.min(index, initializers.length - 1);
            emitWithRelocation(node.relocatesInitializer(initializer) ? 0 : -1, initializers[initializer]);
        }
    }

    @Override
    public void visit(DataAlign node) {
        emitPadding(node, node.padding());
    }

    @Override
    public void visit(DataIncbin node) {
        emit(node.bytes());
    }

    private void emitPadding(Node node, int count) {
        Evaluated fill = node.getChildrenCount() == 2 ? (Evaluated) node.getChild(1) : null;
        for (int i = 0; i < count; i++) {
            if (fill == null) {
                emit((byte) 0);
            } else {
                emitOperand(fill, 1);
            }
        }
    }

    @Override
    public void visit(InstrExpr node) {
        if (node.getExprSizeBytes() == 0) {
            node.collectChild(Evaluated.class).ifPresent(value ->
                    image.requireInvariant(value.relocation, value.position, "RST operand"));
        }
        node.eval()
                .ifPresentOrElse(
                        this::emit,
                        () -> error(valueOutOfBounds(node, 0, 7))
                );
        expectedBytes = node.getExprSizeBytes();
        visitChildren(node);
    }

    @Override
    public void visit(InstrNoArgs node) {
        emit(node.eval());
    }

    @Override
    public void visit(InstrReg node) {
        emit(node.eval());
    }

    @Override
    public void visit(InstrRegExpr node) {
        emit(node.eval());
        expectedBytes = 1;
        visitChildren(node);
    }

    @Override
    public void visit(InstrRegPair node) {
        emit(node.eval());
    }

    @Override
    public void visit(InstrRegPairExpr node) {
        emit(node.eval());
        expectedBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(InstrRegReg node) {
        emit(node.eval());
    }

    @Override
    public void visit(PseudoOrg node) {
        node.collectChild(Evaluated.class)
                .ifPresent(e -> {
                    if (e.value < 0) {
                        error(valueMustBePositive(node));
                    } else {
                        moveTo(e.value, e.value);
                    }
                });
    }

    @Override
    public void visit(PseudoSet node) {
        // Assignments do not emit bytes.
    }

    @Override
    public void visit(Evaluated node) {
        if (expectedBytes > 0) {
            emitOperand(node, expectedBytes);
        }
    }

    private void emitOperand(Evaluated node, int size) {
        int relocation = -1;
        if (image.isPrl()) {
            image.recordReferences(node.relocation);
            relocation = node.relocation.byteOffset(size, node.position);
        }
        if (size == 1) {
            emitWithRelocation(relocation, (byte) node.value);
        } else if (size == 2) {
            emitWithRelocation(relocation, (byte) node.value, (byte) (node.value >>> 8));
        }
    }

    private void emit(byte... bytes) {
        emitWithRelocation(-1, bytes);
    }

    private void emitWithRelocation(int relocation, byte... bytes) {
        image.add(loadAddress, logicalAddress, relocation, bytes);
        loadAddress += bytes.length;
        logicalAddress += bytes.length;
    }
}
