/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import java.util.function.IntUnaryOperator;

/**
 * The instruction being executed, decoded from the bytes the engine fetches.
 */
final class Instruction {
    static final int MAX_BYTES = 15;
    private final int[] bytes = new int[MAX_BYTES];
    int length, prefixes, opcode, mode, reg, rm, displacement, immediate, second, segment, repeat;
    boolean lock;

    static boolean isPrefix(int opcode) {
        return isSegmentPrefix(opcode) || opcode == 0xf0 || (opcode & 0xfe) == 0xf2;
    }

    private static boolean isSegmentPrefix(int opcode) {
        return (opcode & 0xe7) == 0x26;
    }

    void read(IntUnaryOperator source, Runnable beforeImmediate) {
        length = 0;
        segment = -1;
        repeat = 0;
        lock = false;
        for (; ; ) {
            opcode = next(source);
            if (isSegmentPrefix(opcode)) {
                segment = (opcode >>> 3) & 3;
            } else if (opcode == 0xf2 || opcode == 0xf3) {
                repeat = opcode;
            } else if (opcode == 0xf0) {
                lock = true;
            } else {
                break;
            }
        }
        prefixes = length - 1;
        // The original decoder ignores these bits for the conditional jump and return families.
        if ((opcode & 0xf0) == 0x60) opcode |= 0x10;
        if ((opcode & 0xf6) == 0xc0) opcode |= 2;
        int op = opcode;
        int encoding = EmulatorTables.ENCODING[op];
        mode = 3;
        if ((encoding & EmulatorTables.MOD_RM) != 0) {
            int modrm = next(source);
            mode = modrm >>> 6;
            reg = (modrm >>> 3) & 7;
            if (op == 0xff && reg == 7) reg = 6; // PUSH alias
            rm = modrm & 7;
            displacement = mode == 2 || mode == 0 && rm == 6 ? word(source)
                    : mode == 1 ? (byte) next(source) : 0;
        }
        int size = encoding & 7;
        if (op >= 0xf6 && op <= 0xf7 && reg < 2) size = 1 + (op & 1);
        if (length + size > MAX_BYTES) throw new IllegalArgumentException("Too many instruction prefixes");
        if (size != 0) beforeImmediate.run();
        switch (size) {
            case 4:
                immediate = word(source);
                second = word(source);
                break;
            case 2:
                immediate = word(source);
                break;
            case 1:
                immediate = next(source);
                break;
            default:
                immediate = 0;
                break;
        }
    }

    int fetched(int index) {
        return bytes[index];
    }

    private int next(IntUnaryOperator source) {
        if (length == MAX_BYTES) throw new IllegalArgumentException("Too many instruction prefixes");
        int value = source.applyAsInt(length);
        bytes[length++] = value;
        return value;
    }

    private int word(IntUnaryOperator source) {
        int lo = next(source);
        return lo | next(source) << 8;
    }
}
