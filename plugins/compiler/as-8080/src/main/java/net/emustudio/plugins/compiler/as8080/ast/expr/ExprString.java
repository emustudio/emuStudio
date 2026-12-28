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
import java.util.Objects;

public class ExprString extends Node {
    public final String string;

    public ExprString(SourceCodePosition position, String string) {
        super(position);
        this.string = Objects.requireNonNull(string);
    }

    public ExprString(Path fileName, Token str) {
        super(positionFromToken(fileName, str));
        String text = str.getText();
        this.string = text.substring(1, text.length() - 1);
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new ExprString(position, string);
    }

    @Override
    public Evaluated eval(Integer currentAddress, NameSpace env) {
        if (string.length() == 1) {
            return new Evaluated(position, string.charAt(0) & 0xFF);
        }
        return null;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        ExprString that = (ExprString) o;
        return Objects.equals(string, that.string);
    }

    @Override
    protected String toStringShallow() {
        return "ExprString(" + string + ")";
    }
}
