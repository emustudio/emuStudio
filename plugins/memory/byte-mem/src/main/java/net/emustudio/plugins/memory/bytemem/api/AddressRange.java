/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
        int bits = Math.max(to > 0xFFFF ? 20 : 16, 32 - Integer.numberOfLeadingZeros(to));
        return Numbers.formatHex(from, bits) + "-" + Numbers.formatHex(to, bits);
    }
}
