/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.ast.Program;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static net.emustudio.plugins.compiler.as8080.CompileError.directiveError;
import static net.emustudio.emulib.plugin.compiler.antlr.ParsingUtils.normalizeId;

public final class CheckRepeatVisitor extends NodeVisitor {
    private final Map<String, PseudoMacroDef> macros = new HashMap<>();
    private final Set<String> checkedMacroBodies = new HashSet<>();
    private boolean inRepeat;

    @Override
    public void visit(Program node) {
        node.accept(new NodeVisitor() {
            @Override
            public void visit(PseudoMacroDef definition) {
                macros.put(normalizeId(definition.id), definition);
                visitChildren(definition);
            }
        });
        super.visit(node);
    }

    @Override
    public void visit(PseudoRepeat node) {
        boolean outerRepeat = inRepeat;
        inRepeat = true;
        visitChildren(node, 1);
        inRepeat = outerRepeat;
    }

    @Override
    public void visit(PseudoMacroCall node) {
        String id = normalizeId(node.id);
        if (inRepeat && macros.containsKey(id) && checkedMacroBodies.add(id)) {
            visitChildren(macros.get(id));
        }
    }

    @Override
    public void visit(PseudoMacroDef node) {
        if (inRepeat) {
            reject(node, "Macro definitions");
        } else {
            super.visit(node);
        }
    }

    @Override
    public void visit(PseudoLabel node) {
        reject(node, "Labels");
        super.visit(node);
    }

    @Override
    public void visit(PseudoEqu node) {
        reject(node, "EQU");
    }

    @Override
    public void visit(PseudoSet node) {
        reject(node, "Mutable assignments");
    }

    @Override
    public void visit(PseudoOrg node) {
        reject(node, "ORG");
    }

    private void reject(Node node, String statement) {
        if (inRepeat) {
            error(directiveError(node, statement + " cannot appear inside a repeat"));
        }
    }
}
