/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.output.Relocation;
import net.emustudio.plugins.compiler.as8080.visitors.BaseNodeVisitor;

public class Evaluated extends Node {
    public final int value;
    public final boolean isAddress;
    public final Relocation relocation;

    public Evaluated(SourceCodePosition position, int value, boolean isAddress) {
        this(position, value, isAddress, isAddress ? Relocation.address(value) : Relocation.FIXED);
    }

    public Evaluated(SourceCodePosition position, int value, boolean isAddress, Relocation relocation) {
        super(position);
        this.value = value;
        this.isAddress = isAddress;
        this.relocation = relocation;
    }

    public Evaluated(SourceCodePosition position, int value) {
        this(position, value, false);
    }

    public Evaluated(SourceCodePosition position, int value, Relocation relocation) {
        this(position, value, false, relocation);
    }

    @Override
    protected Node mkCopy() {
        return new Evaluated(position, value, isAddress, relocation);
    }

    @Override
    public void accept(BaseNodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;

        Evaluated evaluated = (Evaluated) o;
        return value == evaluated.value;
    }

    @Override
    protected String toStringShallow() {
        return "Evaluated(" + value + ")";
    }
}
