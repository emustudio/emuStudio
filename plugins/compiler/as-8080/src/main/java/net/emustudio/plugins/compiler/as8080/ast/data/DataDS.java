/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.data;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Reserves a byte count and accepts an optional one-byte fill.
 */
public class DataDS extends Node {
    private final BitSet relocations = new BitSet();
    private final List<SourceCodePosition> unknownEscapes = new ArrayList<>();
    private byte[] initializers = new byte[0];

    public DataDS(SourceCodePosition position) {
        super(position);
    }

    public void addUnknownEscape(SourceCodePosition position) {
        unknownEscapes.add(position);
    }

    public List<SourceCodePosition> unknownEscapes() {
        return List.copyOf(unknownEscapes);
    }

    public byte[] initializers() {
        return initializers;
    }

    public void relocateInitializer(int index) {
        relocations.set(index);
    }

    public boolean hasRelocatableInitializers() {
        return !relocations.isEmpty();
    }

    public boolean relocatesInitializer(int index) {
        return relocations.get(index);
    }

    public void setInitializers(byte[] initializers) {
        this.initializers = initializers;
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        DataDS copy = new DataDS(position);
        copy.unknownEscapes.addAll(unknownEscapes);
        return copy;
    }
}
