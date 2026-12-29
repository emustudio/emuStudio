/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.visitors.NodeVisitor;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public abstract class Node {
    public final SourceCodePosition position;
    protected final List<Node> children = new ArrayList<>();
    protected Node parent;
    private int address;
    private Integer minValue;
    private Integer maxValue;
    private Integer sizeBytes;

    public Node(SourceCodePosition position) {
        this.position = Objects.requireNonNull(position);
    }

    public static SourceCodePosition positionFromToken(Path fileName, Token token) {
        return new SourceCodePosition(fileName, token.getLine(), token.getCharPositionInLine());
    }

    public void addChildFirst(Node node) {
        node.parent = this;
        children.add(0, node);
    }

    public Node addChild(Node node) {
        node.parent = this;
        children.add(node);
        return this;
    }

    public void addChildAt(int index, Node node) {
        node.parent = this;
        children.add(index, node);
    }

    public void addChildren(List<Node> nodes) {
        for (Node node : nodes) {
            node.parent = this;
        }
        children.addAll(nodes);
    }

    public List<Node> getChildren() {
        return List.copyOf(children);
    }

    public int getChildrenCount() {
        return children.size();
    }

    @SuppressWarnings("unchecked")
    public <T extends Node> Optional<T> collectChild(Class<T> cl) {
        for (Node child : children) {
            if (cl.isInstance(child)) {
                return Optional.of((T) child);
            }
        }
        return Optional.empty();
    }

    public Optional<Node> getParent() {
        return Optional.ofNullable(parent);
    }

    public Node getChild(int index) {
        return children.get(index);
    }

    public void removeChild(Node node) {
        replaceChild(node, List.of());
    }

    public void replaceChild(Node node, List<Node> replacements) {
        for (int index = 0; index < children.size(); index++) {
            if (children.get(index) == node) {
                children.remove(index);
                node.parent = null;
                for (Node replacement : replacements) {
                    replacement.parent = this;
                }
                children.addAll(index, replacements);
                return;
            }
        }
    }

    protected void clearChildren() {
        for (Node child : children) {
            child.parent = null;
        }
        children.clear();
    }

    public Optional<Node> remove() {
        Optional<Node> parent = getParent();
        parent.ifPresent(p -> p.removeChild(this));
        return parent;
    }

    public void exclude() {
        Optional<Node> parent = getParent();
        parent.ifPresent(p -> p.replaceChild(this, getChildren()));
    }

    public void replaceWith(Node replacement) {
        getParent().ifPresent(p -> p.replaceChild(this, List.of(replacement)));
    }

    public int getAddress() {
        return address;
    }

    public void setAddress(int address) {
        this.address = address;
    }

    public Evaluated eval(Integer currentAddress, NameSpace env) {
        return null;
    }

    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    public String toString() {
        return toString(0);
    }

    private String toString(int indent) {
        String spaces = new String(new char[indent]).replace("\0", " ");
        StringBuilder builder = new StringBuilder(spaces);
        builder
                .append(Integer.toHexString(address))
                .append("> ")
                .append(toStringShallow())
                .append(sizeBytes != null ? "(size=" + sizeBytes + ")" : "");

        for (Node child : children) {
            builder.append("\n").append(child.toString(indent + 2));
        }
        return builder.toString();
    }

    protected String toStringShallow() {
        return getClass().getSimpleName();
    }

    protected abstract Node mkCopy();

    public Node copy() {
        Node copied = mkCopy();
        copied.minValue = minValue;
        copied.maxValue = maxValue;
        copied.sizeBytes = sizeBytes;
        for (Node child : children) {
            copied.addChild(child.copy());
        }
        return copied;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        return !(o == null || getClass() != o.getClass());
    }

    /**
     * Returns the lowest allowed value; null if only the number of bits of a negative value matters.
     */
    public Integer getMinValue() {
        return minValue;
    }

    public Node setRange(int minValue, int maxValue) {
        setMaxValue(maxValue);
        this.minValue = minValue;
        return this;
    }

    public Integer getMaxValue() {
        return maxValue;
    }

    public Node setMaxValue(int maxValue) {
        int wasBits = (int) Math.floor(Math.log10(Math.abs(maxValue)) / Math.log10(2)) + 1;
        this.sizeBytes = (int) Math.ceil(wasBits / 8.0);
        this.maxValue = maxValue;
        return this;
    }

    public Integer getSizeBytes() {
        return sizeBytes;
    }

    public Node setSizeBytes(int bytes) {
        int value = 0;
        for (int i = 0; i < bytes; i++) {
            value <<= 8;
            value |= 0xFF;
        }

        this.sizeBytes = bytes;
        this.maxValue = value;
        return this;
    }
}
