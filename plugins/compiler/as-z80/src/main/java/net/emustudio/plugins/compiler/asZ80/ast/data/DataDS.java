/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.ast.data;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.visitors.NodeVisitor;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * "Data Store" node. Inserts some space.
 * Child is an expression which must not use forward references and must not be negative.
 */
public class DataDS extends Node {
    private byte[] initializers = new byte[0];
    private final BitSet relocations = new BitSet();
    private final List<SourceCodePosition> unknownEscapes = new ArrayList<>();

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


    public DataDS(SourceCodePosition position) {
        super(position);
    }

    @Override
    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    protected Node mkCopy() {
        DataDS copy = new DataDS(position);
        copy.unknownEscapes.addAll(unknownEscapes);
        return copy;
    }
}
