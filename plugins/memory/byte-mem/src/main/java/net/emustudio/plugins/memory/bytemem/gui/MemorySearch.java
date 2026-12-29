/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Search for a sequence of bytes, text or a number in a bank.
 */
public final class MemorySearch {
    private static final Pattern DECIMAL = Pattern.compile("([+-]?\\d+)[dD]?");

    /**
     * How the searched sequence is written.
     */
    public enum Mode {
        BYTES("Bytes"),
        TEXT("Text"),
        INT16("Integer, 16 bits"),
        INT32("Integer, 32 bits"),
        INT64("Integer, 64 bits"),
        FLOAT32("Float, 32 bits"),
        FLOAT64("Float, 64 bits");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        /**
         * @return true if the sequence is a number, which has a byte order
         */
        public boolean isNumber() {
            return this != BYTES && this != TEXT;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * Found sequence.
     */
    public static final class Match {
        /**
         * Address of the first byte.
         */
        public final int address;
        /**
         * Which match in the bank it is, from 1.
         */
        public final int number;
        /**
         * Number of all matches in the bank.
         */
        public final int count;

        private Match(int address, int number, int count) {
            this.address = address;
            this.number = number;
            this.count = count;
        }
    }

    private MemorySearch() {
    }

    /**
     * Parses the searched sequence.
     *
     * @param text  sequence; in {@link Mode#BYTES} values separated by spaces or commas, as cells accept them
     *              ({@code 3E 0A}, {@code 0x3E, 10}); in {@link Mode#TEXT} characters; otherwise one number in any format
     *              of {@link Numbers}, or a decimal fraction if the mode is a float
     * @param mode  how the sequence is written
     * @param order order of bytes of a number
     * @return bytes
     * @throws IllegalArgumentException if the sequence is empty, or a value is not a byte or a number of the given size
     */
    public static byte[] parse(String text, Mode mode, ByteOrder order) {
        if (mode.isNumber()) {
            return parseNumber(text.trim(), mode, order);
        }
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

    private static byte[] parseNumber(String number, Mode mode, ByteOrder order) {
        if (number.isEmpty()) {
            throw new IllegalArgumentException("Enter a number to find");
        }
        ByteBuffer buffer = ByteBuffer.allocate(Long.BYTES).order(order);
        switch (mode) {
            case INT16:
                buffer.putShort(parseInteger(number, Short.SIZE).shortValue());
                break;
            case INT32:
                buffer.putInt(parseInteger(number, Integer.SIZE).intValue());
                break;
            case INT64:
                buffer.putLong(parseInteger(number, Long.SIZE).longValue());
                break;
            case FLOAT32:
                buffer.putFloat(parseFloat(number));
                break;
            default:
                buffer.putDouble(parseDouble(number));
        }
        return Arrays.copyOf(buffer.array(), buffer.position());
    }

    private static BigInteger parseInteger(String number, int bits) {
        BigInteger value = parseInteger(number).orElseThrow(() -> new IllegalArgumentException(
                "'" + number + "' is not an integer up to 64 bits, e.g. 1000, 0x3E8 or -5"));
        if (value.bitLength() > (value.signum() < 0 ? bits - 1 : bits)) {
            throw doesNotFit(number, bits);
        }
        return value;
    }

    private static Optional<BigInteger> parseInteger(String number) {
        Matcher decimal = DECIMAL.matcher(number);
        if (decimal.matches()) {
            return Optional.of(new BigInteger(decimal.group(1)));
        }
        try {
            long value = Numbers.parseLong(number);
            // Hexadecimal, binary and octal numbers may use all 64 bits
            return Optional.of(number.startsWith("-") ? BigInteger.valueOf(value)
                    : new BigInteger(Long.toUnsignedString(value)));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static float parseFloat(String number) {
        float value;
        try {
            value = Float.parseFloat(number);
        } catch (NumberFormatException e) {
            value = parseInteger(number).orElseThrow(() -> notFloat(number)).floatValue();
        }
        if (Float.isInfinite(value) && !number.endsWith("Infinity")) {
            throw doesNotFit(number, Float.SIZE);
        }
        return value;
    }

    private static double parseDouble(String number) {
        double value;
        try {
            value = Double.parseDouble(number);
        } catch (NumberFormatException e) {
            value = parseInteger(number).orElseThrow(() -> notFloat(number)).doubleValue();
        }
        if (Double.isInfinite(value) && !number.endsWith("Infinity")) {
            throw doesNotFit(number, Double.SIZE);
        }
        return value;
    }

    private static IllegalArgumentException notFloat(String number) {
        return new IllegalArgumentException("'" + number + "' is not a number, e.g. 3.14, 1e-5 or 0x10");
    }

    private static IllegalArgumentException doesNotFit(String number, int bits) {
        return new IllegalArgumentException("Number " + number + " does not fit in " + bits + " bits");
    }

    /**
     * Finds a sequence of bytes in a bank, as the CPU would see it if the bank was selected. The search wraps around
     * the end (or the start) of the memory, so it checks all addresses. The memory is not changed.
     *
     * @param memory   memory
     * @param bank     bank
     * @param sequence bytes to find
     * @param from     the first checked address
     * @param forward  true to search towards higher addresses
     * @return the nearest match; empty if the sequence is not in the bank
     */
    public static Optional<Match> find(ByteMemoryContext memory, int bank, byte[] sequence, int from, boolean forward) {
        if (sequence.length == 0) {
            return Optional.empty();
        }
        int found = -1;
        int number = 0;
        int count = 0;
        for (int address = 0; address <= memory.getSize() - sequence.length; address++) {
            if (!matches(memory, bank, sequence, address)) {
                continue;
            }
            count++;
            // Without a match in the direction of the search, it is the first one (forward) or the last one (backward)
            boolean nearest = forward ? (found < from && address >= from) : (address <= from || found > from);
            if (found < 0 || nearest) {
                found = address;
                number = count;
            }
        }
        return (count == 0) ? Optional.empty() : Optional.of(new Match(found, number, count));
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
