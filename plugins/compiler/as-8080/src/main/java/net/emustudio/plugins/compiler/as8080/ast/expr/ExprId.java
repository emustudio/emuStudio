/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.expr;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.NameSpace;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

public class ExprId extends Node {
    public final String id;

    public ExprId(SourceCodePosition position, String id) {
        super(position);
        this.id = Objects.requireNonNull(id);
    }

    public ExprId(Path fileName, Token id) {
        this(positionFromToken(fileName, id), id.getText());
    }

    @Override
    public Evaluated eval(Integer currentAddress, NameSpace env) {
        return env.get(id.toLowerCase(Locale.ENGLISH));
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected String toStringShallow() {
        return "ExprId(" + id + ")";
    }

    @Override
    protected Node mkCopy() {
        return new ExprId(position, id);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        ExprId exprId = (ExprId) o;
        return Objects.equals(id, exprId.id);
    }
}
