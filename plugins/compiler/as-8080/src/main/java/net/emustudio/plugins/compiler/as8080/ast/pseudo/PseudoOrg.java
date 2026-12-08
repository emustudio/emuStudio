/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.pseudo;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

public class PseudoOrg extends Node {

    public enum Kind {
        ORG, DISP, ENT
    }

    public final Kind kind;

    public PseudoOrg(SourceCodePosition position) {
        this(position, Kind.ORG);
    }

    public PseudoOrg(SourceCodePosition position, Kind kind) {
        super(position);
        this.kind = kind;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PseudoOrg && kind == ((PseudoOrg) other).kind;
    }

    @Override
    public int hashCode() {
        return kind.hashCode();
    }

    @Override
    protected String toStringShallow() {
        return kind.name();
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new PseudoOrg(position, kind);
    }
}
