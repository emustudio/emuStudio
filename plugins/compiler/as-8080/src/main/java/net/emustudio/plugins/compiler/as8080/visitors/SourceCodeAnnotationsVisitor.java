/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.ast.data.DataAlign;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDB;
import net.emustudio.plugins.compiler.as8080.ast.data.DataIncbin;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDS;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDW;
import net.emustudio.plugins.compiler.as8080.ast.instr.*;

import java.util.ArrayList;
import java.util.List;

public class SourceCodeAnnotationsVisitor extends NodeVisitor {
    private final long pluginId;
    private final List<Entry> annotations = new ArrayList<>();

    public SourceCodeAnnotationsVisitor(long pluginId) {
        this.pluginId = pluginId;
    }

    public List<Entry> annotations() { return List.copyOf(annotations); }

    public void addLabel(int address, String label) {
        annotations.add(new Entry(pluginId, annotations.size(), address, address + 1, "label", label, null));
    }

    @Override public void visit(DataDB node) { add(node); }
    @Override public void visit(DataDW node) { add(node); }
    @Override public void visit(DataDS node) {
        node.collectChild(Evaluated.class).ifPresent(size -> add(node, size.value));
    }
    @Override public void visit(DataAlign node) { add(node, node.padding()); }
    @Override public void visit(DataIncbin node) { add(node, node.bytes().length); }
    @Override public void visit(InstrExpr node) { add(node); }
    @Override public void visit(InstrNoArgs node) { add(node); }
    @Override public void visit(InstrReg node) { add(node); }
    @Override public void visit(InstrRegExpr node) { add(node); }
    @Override public void visit(InstrRegPair node) { add(node); }
    @Override public void visit(InstrRegPairExpr node) { add(node); }
    @Override public void visit(InstrRegReg node) { add(node); }

    private void add(Node node) {
        add(node, 1);
    }

    private void add(Node node, int byteCount) {
        if (byteCount > 0) {
            int address = node.getAddress();
            annotations.add(new Entry(pluginId, annotations.size(), address, address + byteCount, "source", "", node.position));
        }
    }
}
