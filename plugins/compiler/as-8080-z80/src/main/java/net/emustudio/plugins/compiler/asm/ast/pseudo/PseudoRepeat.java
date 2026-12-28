/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.ast.pseudo;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.visitors.NodeVisitor;

public final class PseudoRepeat extends Node {
    public final String counter;

    public PseudoRepeat(SourceCodePosition position, String counter) {
        super(position);
        this.counter = counter;
    }

    @Override
    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new PseudoRepeat(position, counter);
    }
}
