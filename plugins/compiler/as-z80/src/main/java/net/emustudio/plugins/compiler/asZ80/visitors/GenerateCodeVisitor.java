/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.io.IntelHEX;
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
    private final IntelHEX hex;
    private int expectedBytes;
    private boolean isRelative; // if we should treat Evaluated value as "relative address"
    private int currentAddress; // for computing relative address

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
    public void visit(Instr node) {
        boolean oldIsRelative = isRelative;
        isRelative = node.hasRelativeAddress();
        currentAddress = node.getAddress();

        hex.add(node.eval());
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
            hex.add(b);
        }
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrED node) {
        for (byte b : node.eval()) {
            hex.add(b);
        }
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrXD node) {
        for (byte b : node.eval()) {
            hex.add(b);
        }
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrXDCB node) {
        byte[] eval = node.eval();
        for (int i = 0; i < eval.length - 1; i++) {
            // opcode goes after displacement
            hex.add(eval[i]);
        }
        expectedBytes = 0;
        visitChildren(node);
        hex.add(eval[eval.length - 1]); // opcode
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
    public void visit(Evaluated node) {
        final int value = (isRelative && node.isAddress) ? (node.value - currentAddress - 2) : node.value;

        if (expectedBytes == 1) {
            addByte(value);
        } else if (expectedBytes == 2) {
            addWord(value);
        } else {
            Integer size = node.getSizeBytes();
            if (size != null) {
                if (size == 1) {
                    addByte(value);
                } else if (size == 2) {
                    addWord(value);
                }
            }
        }
    }

    private void addByte(int value) {
        hex.add((byte) (value & 0xFF));
    }

    private void addWord(int value) {
        byte byte0 = (byte) (value & 0xFF);
        byte byte1 = (byte) (value >>> 8);
        hex.add(byte0);
        hex.add(byte1);
    }
}
