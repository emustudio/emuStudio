/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.pseudo;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

public class PseudoOrg extends Node {

    public final boolean loadOrigin;

    public PseudoOrg(SourceCodePosition position, boolean loadOrigin) {
        super(position);
        this.loadOrigin = loadOrigin;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PseudoOrg && loadOrigin == ((PseudoOrg) other).loadOrigin;
    }

    @Override
    public int hashCode() {
        return Boolean.hashCode(loadOrigin);
    }

    @Override
    protected String toStringShallow() {
        return loadOrigin ? "LORG" : "ORG";
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new PseudoOrg(position, loadOrigin);
    }
}
