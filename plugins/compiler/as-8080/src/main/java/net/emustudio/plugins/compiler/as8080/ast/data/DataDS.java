/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.data;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

/**
 * Reserves a byte count and accepts an optional one-byte fill.
 */
public class DataDS extends Node {

    public DataDS(SourceCodePosition position) {
        super(position);
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new DataDS(position);
    }
}
