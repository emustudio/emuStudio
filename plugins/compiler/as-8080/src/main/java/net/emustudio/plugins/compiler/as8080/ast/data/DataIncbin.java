/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.data;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

public final class DataIncbin extends Node {
    public final String filename;
    public final boolean angle;
    private byte[] bytes;

    public DataIncbin(SourceCodePosition position, String filename, boolean angle) {
        super(position);
        this.filename = filename;
        this.angle = angle;
    }

    public byte[] bytes() {
        return bytes;
    }

    public void setBytes(byte[] bytes) {
        this.bytes = bytes;
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        DataIncbin copy = new DataIncbin(position, filename, angle);
        copy.bytes = bytes;
        return copy;
    }
}
