/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.pseudo;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

import java.util.List;

public final class PseudoRepeat extends Node {
    private int iterations = -1;
    private int byteCount;

    public PseudoRepeat(SourceCodePosition position) {
        super(position);
    }

    public boolean isExpanded() {
        return iterations >= 0;
    }

    public int iterations() {
        return iterations;
    }

    public int byteCount() {
        return byteCount;
    }

    public void expand(List<Node> statements, int iterations, int byteCount) {
        clearChildren();
        addChildren(statements);
        this.iterations = iterations;
        this.byteCount = byteCount;
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        PseudoRepeat copy = new PseudoRepeat(position);
        copy.iterations = iterations;
        copy.byteCount = byteCount;
        return copy;
    }
}
