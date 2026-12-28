/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.visitors.NodeVisitor;

/**
 * Defines a symbol at the current statement boundary. A type width marks named data and lets
 * the encoder infer memory operand sizes. An {@code EQU} expression defines a numeric constant.
 */
public final class Declaration extends Node {
    /**
     * Symbol spelling as written in the source file.
     */
    public final String name;
    /**
     * Declared data width in bytes, or zero for an untyped label or constant.
     */
    public final int width;
    /**
     * Expression for {@code EQU}, or {@code null} for an addressable declaration.
     */
    public final Expression constant;

    /**
     * Creates a symbol declaration.
     *
     * @param position position of the name
     * @param name     source spelling of the symbol
     * @param width    data element width in bytes, or zero for an untyped name
     * @param constant value expression for {@code EQU}, otherwise {@code null}
     */
    public Declaration(SourceCodePosition position, String name, int width, Expression constant) {
        super(position);
        this.name = name;
        this.width = width;
        this.constant = constant;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }
}
