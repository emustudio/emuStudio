/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.memory.ram.api;

import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * A named address in the program memory.
 */
@Immutable
public final class RamLabel {
    private final int address;
    private final String name;

    public RamLabel(int address, String name) {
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
        RamLabel that = (RamLabel) o;
        return address == that.address && name.equals(that.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(address, name);
    }
}
