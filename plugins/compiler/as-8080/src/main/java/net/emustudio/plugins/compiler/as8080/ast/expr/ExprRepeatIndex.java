/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.expr;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.NameSpace;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

public final class ExprRepeatIndex extends Node {

    public ExprRepeatIndex(SourceCodePosition position) {
        super(position);
    }

    @Override
    public Evaluated eval(Integer currentAddress, NameSpace env) {
        Integer index = env.getRepeatIndex();
        if (index == null) {
            throw new CompileException(position, "{#} can only be used inside a repeat body");
        }
        return new Evaluated(position, index);
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new ExprRepeatIndex(position);
    }
}
