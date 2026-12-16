/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.plugins.compiler.as8086.ast.Declaration;
import net.emustudio.plugins.compiler.as8086.ast.Directive;
import net.emustudio.plugins.compiler.as8086.ast.Instruction;
import net.emustudio.plugins.compiler.as8086.ast.Node;

import java.util.ArrayList;
import java.util.List;

/**
 * Projects resolved AST addresses into the debugger's live annotation model. Each emitted
 * statement maps its first byte to its source position, and each addressable declaration
 * contributes a label using its original spelling.
 */
public final class SourceCodeAnnotationsVisitor extends NodeVisitor {
    private final long owner;
    private final GenerateCodeVisitor code;
    private final List<Entry> annotations = new ArrayList<>();

    /**
     * Creates an annotation pass after successful code generation.
     *
     * @param owner compiler plugin ID used to replace its previous annotations as a group
     * @param code  completed code generation pass that owns the address mappings
     */
    public SourceCodeAnnotationsVisitor(long owner, GenerateCodeVisitor code) {
        this.owner = owner;
        this.code = code;
    }

    /**
     * Returns the annotations collected so far.
     *
     * @return immutable entries in source order
     */
    public List<Entry> annotations() {
        return List.copyOf(annotations);
    }

    /**
     * Adds a debugger label for an addressable declaration. Constants have no memory address.
     *
     * @param node declaration to look up in the resolved program
     */
    @Override
    public void visit(Declaration node) {
        Integer address = code.addressOf(node);
        if (address != null) {
            annotations.add(new Entry(owner, annotations.size(), address, address + 1, "label", node.name, null));
        }
    }

    /**
     * Maps a data directive to the first byte it emitted. Empty directives have no mapping.
     *
     * @param node data directive to map
     */
    @Override
    public void visit(Directive.Data node) {
        source(node);
    }

    @Override
    public void visit(Directive.Even node) {
        source(node);
    }

    /**
     * Maps an instruction to its starting address, including any prefix bytes.
     *
     * @param node instruction to map
     */
    @Override
    public void visit(Instruction node) {
        source(node);
    }

    private void source(Node node) {
        Integer address = code.addressOf(node);
        if (address != null) {
            annotations.add(new Entry(owner, annotations.size(), address, address + 1, "source", "", node.position));
        }
    }
}
