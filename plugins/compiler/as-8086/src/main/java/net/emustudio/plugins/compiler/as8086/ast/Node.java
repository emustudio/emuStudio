/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.ast;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.visitors.NodeVisitor;

/**
 * Base for statements and declarations in the assembler AST. Each node retains its source
 * position and dispatches to the corresponding overload in a {@link NodeVisitor}.
 */
public abstract class Node {
    /**
     * Source file, line, and column used for diagnostics and debugger mappings.
     */
    public final SourceCodePosition position;

    /**
     * Creates a node at a source position.
     *
     * @param position the position of the node's leading token
     */
    protected Node(SourceCodePosition position) {
        this.position = position;
    }

    /**
     * Dispatches to the overload for this concrete node type.
     *
     * @param visitor assembler pass to run on this node
     */
    public abstract void accept(NodeVisitor visitor);

    /**
     * Creates a diagnostic anchored at this node.
     *
     * @param message explanation to show to the source author
     * @return the exception to report to the compiler
     */
    public CompileException error(String message) {
        return new CompileException(position, message);
    }
}
