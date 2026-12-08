/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDB;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDS;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDW;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoLabel;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.asZ80.ast.instr.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static net.emustudio.plugins.compiler.asZ80.CompileError.addressSpaceExceeded;
import static net.emustudio.plugins.compiler.asZ80.CompileError.unmatchedEnt;
import static net.emustudio.plugins.compiler.asZ80.CompileError.valueMustBePositive;
import static net.emustudio.plugins.compiler.asZ80.CompileError.valueOutOfBounds;

public class GenerateCodeVisitor extends NodeVisitor {
    private static final int ADDRESS_SPACE_SIZE = 0x10000;

    private final IntelHEX hex;
    private final SourceCodeAnnotations annotations = new SourceCodeAnnotations();
    private final List<String> warnings = new ArrayList<>();
    private boolean displaced;
    private int logicalAddress;
    private int loadAddress;
    private int expectedBytes;
    private boolean isRelative; // if we should treat Evaluated value as "relative address"
    private int instructionAddress; // for computing relative address

    public GenerateCodeVisitor(IntelHEX hex) {
        this.hex = Objects.requireNonNull(hex);
    }

    public List<Entry> annotations(long pluginId) {
        return annotations.entries(pluginId);
    }

    public List<String> warnings() {
        return List.copyOf(warnings);
    }

    @Override
    public void visit(DataDB node) {
        expectedBytes = 1;
        visitChildren(node);
    }

    @Override
    public void visit(DataDW node) {
        expectedBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(DataDS node) {
        node.collectChild(Evaluated.class)
                .ifPresent(e -> {
                    if (e.value < 0) {
                        error(valueMustBePositive(e));
                    } else if (reserve(node, e.value)) {
                        hex.add(new byte[e.value]);
                    }
                });
    }

    @Override
    public void visit(Instr node) {
        boolean oldIsRelative = isRelative;
        isRelative = node.hasRelativeAddress();
        instructionAddress = node.getAddress();

        emit(node, node.eval());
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
        emit(node, node.eval());
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrED node) {
        emit(node, node.eval());
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrXD node) {
        emit(node, node.eval());
        expectedBytes = 0;
        visitChildren(node);
    }

    @Override
    public void visit(InstrXDCB node) {
        byte[] eval = node.eval();
        for (int i = 0; i < eval.length - 1; i++) {
            // opcode goes after displacement
            emit(node, eval[i]);
        }
        expectedBytes = 0;
        visitChildren(node);
        emit(node, eval[eval.length - 1]); // opcode
    }

    @Override
    public void visit(PseudoLabel node) {
        if (loadAddress < ADDRESS_SPACE_SIZE) {
            annotations.addLabel(loadAddress, node.label);
        }
        visitChildren(node);
    }

    @Override
    public void visit(PseudoOrg node) {
        switch (node.kind) {
            case ENT:
                if (!displaced) {
                    error(unmatchedEnt(node));
                } else {
                    logicalAddress = loadAddress;
                    displaced = false;
                }
                break;
            case DISP:
                if (displaced) {
                    warn(node, "Nested DISP ignored");
                } else {
                    displaced = true;
                    setOrigin(node);
                }
                break;
            case ORG:
                if (displaced) {
                    warn(node, "ORG inside DISP changes only the logical address");
                }
                setOrigin(node);
                break;
        }
    }

    private void setOrigin(PseudoOrg node) {
        node.collectChild(Evaluated.class).ifPresent(value -> {
            int address = value.value;
            if (address < 0 || address >= ADDRESS_SPACE_SIZE) {
                error(valueOutOfBounds(node, 0, ADDRESS_SPACE_SIZE - 1));
                return;
            }
            logicalAddress = address;
            if (!displaced) {
                loadAddress = address;
                hex.setNextAddress(address);
            }
        });
    }

    private void warn(PseudoOrg node, String message) {
        warnings.add(node.position + " " + message);
    }

    @Override
    public void visit(Evaluated node) {
        int value = (isRelative && node.isAddress) ? (node.value - instructionAddress - 2) : node.value;
        Node statement = node.getParent().orElse(node);
        Integer size = expectedBytes == 0 ? node.getSizeBytes() : Integer.valueOf(expectedBytes);
        if (size == null) {
            return;
        }
        if (size == 1) {
            emit(statement, (byte) value);
        } else if (size == 2) {
            emit(statement, (byte) value, (byte) (value >>> 8));
        }
    }

    private void emit(Node statement, byte... bytes) {
        if (reserve(statement, bytes.length)) {
            hex.add(bytes);
        }
    }

    private boolean reserve(Node statement, int count) {
        if (count > ADDRESS_SPACE_SIZE - logicalAddress) {
            error(addressSpaceExceeded(statement, "logical"));
            return false;
        }
        if (count > ADDRESS_SPACE_SIZE - loadAddress) {
            error(addressSpaceExceeded(statement, "physical"));
            return false;
        }

        Node source = statement.getParent().filter(DataDB.class::isInstance).orElse(statement);
        annotations.addSource(source, loadAddress, count);
        logicalAddress += count;
        loadAddress += count;
        return true;
    }
}
