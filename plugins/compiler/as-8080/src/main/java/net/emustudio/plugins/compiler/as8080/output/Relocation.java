/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.output;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.util.Objects;

/** Describes how an expression changes when its image moves by whole pages. */
public final class Relocation {
    enum Kind { FIXED, ADDRESS, HIGH_BYTE, UNSUPPORTED }

    public static final Relocation FIXED = new Relocation(Kind.FIXED, Integer.MAX_VALUE, Integer.MIN_VALUE);

    final Kind kind;
    final int firstReference;
    final int lastReference;

    private Relocation(Kind kind, int firstReference, int lastReference) {
        this.kind = kind;
        this.firstReference = firstReference;
        this.lastReference = lastReference;
    }

    public static Relocation address(int address) {
        return new Relocation(Kind.ADDRESS, address, address);
    }

    private Relocation withKind(Kind result) {
        return kind == result ? this : new Relocation(result, firstReference, lastReference);
    }

    private Relocation combine(Relocation other, Kind result) {
        int first = Math.min(firstReference, other.firstReference);
        int last = Math.max(lastReference, other.lastReference);
        return first > last && result == Kind.FIXED ? FIXED : new Relocation(result, first, last);
    }

    public boolean isAddress() {
        return kind == Kind.ADDRESS;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Relocation)) {
            return false;
        }
        Relocation value = (Relocation) other;
        return kind == value.kind && firstReference == value.firstReference && lastReference == value.lastReference;
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, firstReference, lastReference);
    }

    public Relocation add(Relocation right) {
        if (kind == Kind.FIXED) {
            return combine(right, right.kind);
        }
        return combine(right, right.kind == Kind.FIXED ? kind : Kind.UNSUPPORTED);
    }

    public Relocation subtract(Relocation right) {
        Kind result;
        if (right.kind == Kind.FIXED) {
            result = kind;
        } else if (kind == right.kind && kind != Kind.UNSUPPORTED) {
            result = Kind.FIXED;
        } else {
            result = Kind.UNSUPPORTED;
        }
        return combine(right, result);
    }

    public Relocation shiftRight(Relocation right, int bits) {
        if (kind == Kind.ADDRESS && right.kind == Kind.FIXED && bits == 8) {
            return combine(right, Kind.HIGH_BYTE);
        }
        return invariantOperation(right);
    }

    public Relocation and(int leftValue, Relocation right, int rightValue) {
        if ((isAddress() && right.isLowByteMask(rightValue)) || (right.isAddress() && isLowByteMask(leftValue))) {
            return combine(right, Kind.FIXED);
        }
        return invariantOperation(right);
    }

    private boolean isLowByteMask(int value) {
        return kind == Kind.FIXED && value >= 0 && value <= 0xff;
    }

    public Relocation invariantOperation(Relocation right) {
        return combine(right, kind == Kind.FIXED && right.kind == Kind.FIXED ? Kind.FIXED : Kind.UNSUPPORTED);
    }

    public Relocation invariantOperation() {
        return kind == Kind.FIXED ? this : withKind(Kind.UNSUPPORTED);
    }

    public void requireInvariant(SourceCodePosition position, String operand) {
        if (kind != Kind.FIXED) {
            throw new CompileException(position, "PRL requires a page-invariant " + operand);
        }
    }

    public int byteOffset(int size, SourceCodePosition position) {
        if (kind == Kind.FIXED) {
            return -1;
        }
        if (kind == Kind.ADDRESS && size == 2) {
            return 1;
        }
        if (kind == Kind.HIGH_BYTE && size == 1) {
            return 0;
        }
        throw new CompileException(position, "Expression cannot be represented by PRL page relocation");
    }
}
