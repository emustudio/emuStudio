/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDB;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDS;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDW;
import net.emustudio.plugins.compiler.as8080.ast.instr.*;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoLabel;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoOrg;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static net.emustudio.plugins.compiler.as8080.CompileError.addressSpaceExceeded;
import static net.emustudio.plugins.compiler.as8080.CompileError.unmatchedEnt;
import static net.emustudio.plugins.compiler.as8080.CompileError.valueMustBePositive;
import static net.emustudio.plugins.compiler.as8080.CompileError.valueOutOfBounds;

public class GenerateCodeVisitor extends NodeVisitor {
    private static final int ADDRESS_SPACE_SIZE = 0x10000;

    private final IntelHEX hex;
    private final SourceCodeAnnotations annotations = new SourceCodeAnnotations();
    private final List<String> warnings = new ArrayList<>();
    private boolean displaced;
    private int logicalAddress;
    private int loadAddress;
    private int expectedBytes;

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
    public void visit(InstrExpr node) {
        node.eval()
                .ifPresentOrElse(
                        opcode -> emit(node, opcode),
                        () -> error(valueOutOfBounds(node, 0, 7))
                );
        expectedBytes = node.getExprSizeBytes();
        visitChildren(node);
    }

    @Override
    public void visit(InstrNoArgs node) {
        emit(node, node.eval());
    }

    @Override
    public void visit(InstrReg node) {
        emit(node, node.eval());
    }

    @Override
    public void visit(InstrRegExpr node) {
        emit(node, node.eval());
        expectedBytes = 1;
        visitChildren(node);
    }

    @Override
    public void visit(InstrRegPair node) {
        emit(node, node.eval());
    }

    @Override
    public void visit(InstrRegPairExpr node) {
        emit(node, node.eval());
        expectedBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(InstrRegReg node) {
        emit(node, node.eval());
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
        Node statement = node.getParent().orElse(node);
        if (expectedBytes == 1) {
            emit(statement, (byte) node.value);
        } else if (expectedBytes == 2) {
            emit(statement, (byte) node.value, (byte) (node.value >>> 8));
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
