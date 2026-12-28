/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

import java.nio.file.Path;
import java.util.Objects;

public class Program extends Node {
    private final NameSpace env;

    public Program(SourceCodePosition position, NameSpace env) {
        super(position);
        this.env = Objects.requireNonNull(env);
    }

    public Program(Path fileName, NameSpace env) {
        this(new SourceCodePosition(fileName, 1, 0), env);
    }

    public Program(Path fileName) {
        this(fileName, new NameSpace());
    }

    public NameSpace env() {
        return env;
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new Program(position, env);
    }
}
