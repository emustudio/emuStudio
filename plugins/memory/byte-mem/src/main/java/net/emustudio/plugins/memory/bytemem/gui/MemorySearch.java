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
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;

/**
 * Search for a sequence of bytes in a bank.
 */
public final class MemorySearch {

    /**
     * How the searched sequence is written.
     */
    public enum Mode {
        BYTES("Bytes"),
        TEXT("Text");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private MemorySearch() {
    }

    /**
     * Parses the searched sequence.
     *
     * @param text sequence; in {@link Mode#BYTES} values separated by spaces or commas, as cells accept them
     *             ({@code 3E 0A}, {@code 0x3E, 10}); in {@link Mode#TEXT} characters
     * @param mode how the sequence is written
     * @return bytes
     * @throws IllegalArgumentException if the sequence is empty or a value is not a byte
     */
    public static byte[] parse(String text, Mode mode) {
        if (mode == Mode.TEXT) {
            if (text.isEmpty()) {
                throw new IllegalArgumentException("Enter text to find");
            }
            byte[] bytes = new byte[text.length()];
            for (int i = 0; i < bytes.length; i++) {
                char character = text.charAt(i);
                if (character > 0xFF) {
                    throw new IllegalArgumentException("Character " + character + " does not fit in a byte");
                }
                bytes[i] = (byte) character;
            }
            return bytes;
        }
        if (text.isBlank()) {
            throw new IllegalArgumentException("Enter bytes to find, e.g. 3E 0A");
        }
        String[] values = text.trim().split("[\\s,]+");
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = MemoryTableModel.parseValue(values[i], false);
        }
        return bytes;
    }

    /**
     * Finds a sequence of bytes in a bank, as the CPU would see it if the bank was selected. The search wraps around
     * the end (or the start) of the memory, so it checks all addresses. The memory is not changed.
     *
     * @param memory   memory
     * @param bank     bank
     * @param sequence bytes to find
     * @param from     address where the search starts
     * @param forward  true to search towards higher addresses
     * @return address of the first byte of the sequence; -1 if it is not found
     */
    public static int find(ByteMemoryContext memory, int bank, byte[] sequence, int from, boolean forward) {
        int count = memory.getSize() - sequence.length + 1;
        if (sequence.length == 0 || count <= 0) {
            return -1;
        }
        int start;
        if (from < 0 || from >= count) {
            start = forward ? 0 : count - 1;
        } else {
            start = from;
        }
        for (int i = 0; i < count; i++) {
            int address = forward ? (start + i) % count : Math.floorMod(start - i, count);
            if (matches(memory, bank, sequence, address)) {
                return address;
            }
        }
        return -1;
    }

    private static boolean matches(ByteMemoryContext memory, int bank, byte[] sequence, int address) {
        for (int i = 0; i < sequence.length; i++) {
            if (memory.peekBank(bank, address + i) != sequence[i]) {
                return false;
            }
        }
        return true;
    }
}
