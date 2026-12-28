/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.visitors.NodeVisitor;

import java.util.ArrayList;
import java.util.List;

/**
 * Root of a flat assembly unit. Keeping declarations and byte-producing nodes in source order
 * lets visitors assign addresses consistently during layout and emission.
 */
public final class Program extends Node {
    /**
     * Nodes appended by the parse-tree visitor and read in source order by assembler passes.
     */
    public final List<Node> statements = new ArrayList<>();

    /**
     * Creates an empty translation unit.
     *
     * @param position start of the source file
     */
    public Program(SourceCodePosition position) {
        super(position);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }
}
