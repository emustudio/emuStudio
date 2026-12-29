/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp.api;

import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * A named address in the memory.
 */
@Immutable
public final class RaspLabel {
    private final int address;
    private final String name;

    public RaspLabel(int address, String name) {
        if (address < 0) {
            throw new IllegalArgumentException("Address of a label must not be negative: " + address);
        }
        this.address = address;
        this.name = Objects.requireNonNull(name);
    }

    public int getAddress() {
        return address;
    }

    public String getName() {
        return name;
    }

    @Override
    public String toString() {
        return name;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        RaspLabel that = (RaspLabel) o;
        return address == that.address && name.equals(that.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(address, name);
    }
}
