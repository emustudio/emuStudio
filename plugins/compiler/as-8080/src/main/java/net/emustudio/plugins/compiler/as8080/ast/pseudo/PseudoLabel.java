/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.pseudo;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.NameSpace;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.Objects;

public class PseudoLabel extends Node {
    public final String label;

    public PseudoLabel(SourceCodePosition position, String label) {
        super(position);
        this.label = Objects.requireNonNull(label);
    }

    public PseudoLabel(Path fileName, Token label) {
        super(positionFromToken(fileName, label));
        String text = label.getText();
        this.label = text.substring(0, text.length() - 1);
    }

    @Override
    public Evaluated eval(Integer currentAddress, NameSpace env) {
        return currentAddress != null ? new Evaluated(position, currentAddress, true) : null;
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected String toStringShallow() {
        return "Label(" + label + ")";
    }

    @Override
    protected Node mkCopy() {
        return new PseudoLabel(position, label);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        PseudoLabel pseudoLabel1 = (PseudoLabel) o;
        return Objects.equals(label, pseudoLabel1.label);
    }
}
