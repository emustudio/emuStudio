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
package net.emustudio.application.annotations;

import java.util.Arrays;
import java.util.BitSet;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Set of addresses which can be read without locks and allocations. Pages of 4096 addresses are created when an address in
 * them is set.
 * <p>
 * Any thread can call {@link #get(int)}. Only one thread at a time can change the bitmap.
 */
final class AddressBitmap {
    private static final int PAGE_BITS = 12;
    private static final int WORDS_PER_PAGE = 1 << (PAGE_BITS - 6);

    // a published array is never changed; a new page is published in a copy
    private volatile AtomicLongArray[] pages = new AtomicLongArray[0];

    boolean get(int address) {
        AtomicLongArray[] current = pages;
        int page = address >>> PAGE_BITS;
        if (address < 0 || page >= current.length) {
            return false;
        }
        AtomicLongArray words = current[page];
        return words != null && (words.get((address >>> 6) & (WORDS_PER_PAGE - 1)) & (1L << address)) != 0;
    }

    /**
     * Adds a range of addresses.
     *
     * @param start first address
     * @param end   address after the last one
     */
    void set(int start, int end) {
        forEachWord(start, end, (words, index, mask, first) -> words.set(index, words.get(index) | mask));
    }

    /**
     * Replaces a range of addresses. Every word changes at once, so an address which stays set is never seen unset.
     *
     * @param start   first address
     * @param end     address after the last one
     * @param covered addresses which stay set; bit 0 is {@code start}
     */
    void replace(int start, int end, BitSet covered) {
        forEachWord(start, end, (words, index, mask, first) -> {
            int from = first - start;
            long[] kept = covered.get(from, from + Long.bitCount(mask)).toLongArray();
            long bits = (kept.length == 0 ? 0 : kept[0]) << Long.numberOfTrailingZeros(mask);
            words.set(index, (words.get(index) & ~mask) | bits);
        });
    }

    private void forEachWord(int start, int end, WordAction action) {
        long address = start;
        while (address < end) {
            int page = (int) (address >>> PAGE_BITS);
            AtomicLongArray words = page(page);
            int bit = (int) (address & 63);
            int count = (int) Math.min(64 - bit, end - address);
            long mask = (count == 64) ? -1L : ((1L << count) - 1) << bit;
            action.apply(words, (int) ((address >>> 6) & (WORDS_PER_PAGE - 1)), mask, (int) address);
            address += count;
        }
    }

    private AtomicLongArray page(int page) {
        AtomicLongArray[] current = pages;
        if (page < current.length && current[page] != null) {
            return current[page];
        }
        AtomicLongArray[] copy = Arrays.copyOf(current, Math.max(current.length, page + 1));
        AtomicLongArray words = new AtomicLongArray(WORDS_PER_PAGE);
        copy[page] = words;
        pages = copy;
        return words;
    }

    @FunctionalInterface
    private interface WordAction {
        void apply(AtomicLongArray words, int index, long mask, int first);
    }
}
