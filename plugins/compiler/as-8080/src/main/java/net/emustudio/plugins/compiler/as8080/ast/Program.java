/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast;

import net.emustudio.plugins.compiler.as8080.visitors.NodeVisitor;

import java.util.Objects;

public class Program extends Node {
    private final NameSpace env;

    public Program(int line, int column, NameSpace env) {
        super(line, column);
        this.env = Objects.requireNonNull(env);
    }

    public Program(NameSpace env) {
        this(0, 0, env);
    }

    public Program() {
        this(new NameSpace());
    }

    public NameSpace env() {
        return env;
    }

    @Override
    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new Program(line, column, env);
    }
}
