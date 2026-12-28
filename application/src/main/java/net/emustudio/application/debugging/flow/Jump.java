/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.flow;

import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * An instruction which was not followed by the next one in the memory.
 */
@Immutable
public final class Jump {
    private final int source;
    private final int target;

    public Jump(int source, int target) {
        this.source = source;
        this.target = target;
    }

    /**
     * @return address of the instruction which jumped
     */
    public int getSource() {
        return source;
    }

    /**
     * @return address of the instruction executed after it
     */
    public int getTarget() {
        return target;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Jump && ((Jump) o).source == source && ((Jump) o).target == target;
    }

    @Override
    public int hashCode() {
        return Objects.hash(source, target);
    }

    @Override
    public String toString() {
        return source + " -> " + target;
    }
}
