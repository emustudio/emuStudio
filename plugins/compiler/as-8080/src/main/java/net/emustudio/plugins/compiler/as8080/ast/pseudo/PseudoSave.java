/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.pseudo;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;
import net.emustudio.plugins.compiler.as8080.output.SaveRequest;

public final class PseudoSave extends Node {
    public final SaveRequest.Kind kind;
    public final String filename;
    public final String tapeName;

    public PseudoSave(SourceCodePosition position, SaveRequest.Kind kind, String filename, String tapeName) {
        super(position);
        this.kind = kind;
        this.filename = filename;
        this.tapeName = tapeName;
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        return new PseudoSave(position, kind, filename, tapeName);
    }
}
