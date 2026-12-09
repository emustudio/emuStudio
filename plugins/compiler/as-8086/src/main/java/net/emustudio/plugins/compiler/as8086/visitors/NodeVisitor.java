/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.plugins.compiler.as8086.ast.Declaration;
import net.emustudio.plugins.compiler.as8086.ast.Directive;
import net.emustudio.plugins.compiler.as8086.ast.Instruction;
import net.emustudio.plugins.compiler.as8086.ast.Node;
import net.emustudio.plugins.compiler.as8086.ast.Program;

/**
 * Base for passes over the assembler AST. A node calls the overload for its own type through
 * {@link Node#accept(NodeVisitor)}. Passes override the statement kinds they need.
 */
public abstract class NodeVisitor {
    /**
     * Visits statements in source order. This order determines label addresses and emitted bytes.
     * @param program parsed translation unit
     */
    public void visit(Program program) {
        for (Node node : program.statements) node.accept(this);
    }

    /**
     * Visits a label, named data declaration, or constant definition.
     * @param node declaration with its source name and optional constant expression
     */
    public void visit(Declaration node) { }

    /**
     * Visits a directive that sets the location counter.
     * @param node origin directive and its address expression
     */
    public void visit(Directive.Origin node) { }

    /**
     * Visits the final directive, which may specify the initial execution address.
     * @param node end directive and its optional entry expression
     */
    public void visit(Directive.End node) { }

    /** Visits a marker that selects whether padding uses code or data bytes. */
    public void visit(Directive.Section node) { }

    /** Visits a directive that aligns the current address. */
    public void visit(Directive.Even node) { }

    /** Visits an assertion that emits no bytes. */
    public void visit(Directive.AssertZero node) { }

    /**
     * Visits a data directive. The pass that handles it decides how to traverse nested initializers.
     * @param node data directive with its element size and initializers
     */
    public void visit(Directive.Data node) { }

    /**
     * Visits one machine instruction.
     * @param node mnemonic, optional prefix, and operands in source order
     */
    public void visit(Instruction node) { }
}
