/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.plugins.compiler.asZ80.output.ProgramImage;
import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataAlign;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDB;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataIncbin;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDS;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDW;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.asZ80.ast.instr.*;

import java.util.Objects;

import static net.emustudio.plugins.compiler.asZ80.CompileError.valueMustBePositive;

public class GenerateCodeVisitor extends NodeVisitor {
    private final ProgramImage image;
    private int loadAddress;
    private int logicalAddress;
    private int expectedBytes;
    private boolean isRelative; // if we should treat Evaluated value as "relative address"
    private int currentAddress; // for computing relative address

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
                emitOperand(fill, fill.value, 1, false);
            }
        }
    }

    @Override
    public void visit(Instr node) {
        boolean oldIsRelative = isRelative;
        isRelative = node.hasRelativeAddress();
        currentAddress = node.getAddress();

        emit(node.eval());
        Integer sb = node.getSizeBytes();
        int instrSize = sb != null ? sb : 1;
        if (instrSize > 1) {
            expectedBytes = 0;
            visitChildren(node);
        }
        isRelative = oldIsRelative;
    }

    @Override
    public void visit(InstrCB node) {
        for (byte b : node.eval()) {
            emit(b);
        }
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrED node) {
        for (byte b : node.eval()) {
            emit(b);
        }
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrXD node) {
        for (byte b : node.eval()) {
            emit(b);
        }
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrXDCB node) {
        byte[] eval = node.eval();
        for (int i = 0; i < eval.length - 1; i++) {
            // opcode goes after displacement
            emit(eval[i]);
        }
        expectedBytes = 0;
        visitChildren(node);
        emit(eval[eval.length - 1]); // opcode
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
    public void visit(Evaluated node) {
        Integer size = expectedBytes == 0 ? node.getSizeBytes() : Integer.valueOf(expectedBytes);
        if (size == null) {
            return;
        }
        boolean address = image.isPrl() ? node.relocation.isAddress() : node.isAddress;
        int value = isRelative && address ? node.value - currentAddress - 2 : node.value;
        if (image.isPrl() && isRelative) {
            image.recordBranchTarget(currentAddress + 2 + (byte) value);
        }
        emitOperand(node, value, size, isRelative);
    }

    private void emitOperand(Evaluated node, int value, int size, boolean relative) {
        int relocation = -1;
        if (image.isPrl()) {
            image.recordReferences(node.relocation);
            if (!relative) {
                relocation = node.relocation.byteOffset(size, node.position);
            }
        }
        if (size == 1) {
            emitWithRelocation(relocation, (byte) value);
        } else if (size == 2) {
            emitWithRelocation(relocation, (byte) value, (byte) (value >>> 8));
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
