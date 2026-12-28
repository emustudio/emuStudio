/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.expr;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.NameSpace;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;

public class ExprNumber extends Node {
    public final int number;

    public ExprNumber(SourceCodePosition position, int number) {
        super(position);
        this.number = number;
    }

    public ExprNumber(Path fileName, Token number) {
        this(positionFromToken(fileName, number), parse(positionFromToken(fileName, number), number.getText()));
    }

    private static int parse(SourceCodePosition position, String number) {
        try {
            return Numbers.parseInt(number);
        } catch (NumberFormatException e) {
            throw new CompileException("Invalid number (" + e.getMessage() + ")", position, e);
        }
    }

    @Override
    public Evaluated eval(Integer currentAddress, NameSpace env) {
        return new Evaluated(position, number);
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected String toStringShallow() {
        return "ExprNumber(" + number + ")";
    }

    @Override
    protected Node mkCopy() {
        return new ExprNumber(position, number);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        ExprNumber that = (ExprNumber) o;
        return number == that.number;
    }
}
