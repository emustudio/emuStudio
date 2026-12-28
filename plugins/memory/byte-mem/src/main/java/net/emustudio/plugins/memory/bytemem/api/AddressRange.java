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
package net.emustudio.plugins.memory.bytemem.api;

import net.emustudio.emulib.number.Numbers;
import net.jcip.annotations.Immutable;

/**
 * Range of addresses; both ends are included.
 */
@Immutable
public final class AddressRange {
    private final int from;
    private final int to;

    /**
     * Creates a range.
     *
     * @param from first address
     * @param to   last address
     * @throws IllegalArgumentException if an address is negative or the range is empty
     */
    public AddressRange(int from, int to) {
        if (from < 0 || to < from) {
            throw new IllegalArgumentException("Range " + from + " - " + to + " is not valid");
        }
        this.from = from;
        this.to = to;
    }

    /**
     * @return first address
     */
    public int getFrom() {
        return from;
    }

    /**
     * @return last address
     */
    public int getTo() {
        return to;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AddressRange)) return false;
        AddressRange that = (AddressRange) o;
        return from == that.from && to == that.to;
    }

    @Override
    public int hashCode() {
        return 31 * from + to;
    }

    @Override
    public String toString() {
        return Numbers.formatHex(from, 16) + "-" + Numbers.formatHex(to, 16);
    }
}
