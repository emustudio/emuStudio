/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.plugins.compiler.as8086.ast.Declaration;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static net.emustudio.plugins.compiler.as8086.visitors.CreateExprVisitor.upper;

/**
 * Builds the case-insensitive symbol table before layout. Forward references can distinguish a
 * data name from an untyped label using its declaration, even before an address is available.
 */
public final class CheckDeclarationsVisitor extends NodeVisitor {
    private final Map<String, Symbol> symbols = new HashMap<>();
    private final Set<String> macroNames;

    /**
     * Creates the declaration pass with the names reserved by macro definitions.
     *
     * @param macroNames case-folded names from macro expansion
     */
    public CheckDeclarationsVisitor(Set<String> macroNames) {
        this.macroNames = macroNames;
    }

    /**
     * Registers a declaration under its case-folded name and keeps its source spelling for diagnostics.
     *
     * @param node declaration to register
     * @throws net.emustudio.emulib.plugin.compiler.CompileException if the name was already declared
     */
    @Override
    public void visit(Declaration node) {
        String name = upper(node.name);
        if (macroNames.contains(name) || symbols.putIfAbsent(name, new Symbol(node)) != null) {
            throw node.error("Duplicate symbol " + node.name);
        }
    }

    Symbol find(String name) {
        return symbols.get(upper(name));
    }

    static final class Symbol {
        final Declaration declaration;
        Integer address;
        Long value;
        boolean evaluating;

        Symbol(Declaration declaration) {
            this.declaration = declaration;
        }
    }
}
