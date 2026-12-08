/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

final class EmulatorTables {
    /** Sign, zero and even-parity flags for an 8-bit result. */
    static final int[] SZP = byteResultFlags();

    private static int[] byteResultFlags() {
        int[] flags = new int[256];
        for (int value = 0; value < flags.length; value++) {
            flags[value] = (value & 0x80) | ((Integer.bitCount(value) & 1) == 0 ? 0x04 : 0);
        }
        flags[0] |= 0x40;
        return flags;
    }

    static final int EXPLICIT_TIMING = 0x001;
    static final int MEMORY_READ_TIMING = 0x002;
    static final int ALU_MEMORY_READ = 0x004;
    static final int MULTIPLY_DIVIDE_GROUP = 0x008;
    static final int TWO_CLOCK_DECODE = 0x010;
    static final int PREFIXED_WORD_ALU = 0x020;
    static final int SUSPEND_ON_DECODE = 0x040;
    static final int SUSPEND_ON_STALLED_8088_OPCODE = 0x080;
    static final int SUSPEND_ON_UNPREFIXED_QUEUED_OPCODE = 0x100;
    static final int DIRECT_TRANSFER = 0x200;
    static final int LOOP_TIMING = 0x400;
    static final int CONTROL_GROUP = 0x800;
    static final int SHORT_BRANCH = 0x1000;

    /** Timing flags indexed by the decoded opcode. */
    static final short[] OPCODE_TIMING = {
        /* 00 */ 0x006, 0x006, 0x006, 0x006, 0x010, 0x030, 0x081, 0x101,
        /* 08 */ 0x006, 0x006, 0x006, 0x006, 0x010, 0x030, 0x081, 0x101,
        /* 10 */ 0x006, 0x006, 0x006, 0x006, 0x010, 0x030, 0x081, 0x101,
        /* 18 */ 0x006, 0x006, 0x006, 0x006, 0x010, 0x030, 0x081, 0x101,
        /* 20 */ 0x006, 0x006, 0x006, 0x006, 0x010, 0x030,     0,     0,
        /* 28 */ 0x006, 0x006, 0x006, 0x006, 0x010, 0x030,     0,     0,
        /* 30 */ 0x006, 0x006, 0x006, 0x006, 0x010, 0x030,     0, 0x001,
        /* 38 */ 0x006, 0x006, 0x006, 0x006, 0x010, 0x030,     0, 0x001,
        /* 40 */     0,     0,     0,     0,     0,     0,     0,     0,
        /* 48 */     0,     0,     0,     0,     0,     0,     0,     0,
        /* 50 */ 0x081, 0x081, 0x081, 0x081, 0x081, 0x081, 0x081, 0x081,
        /* 58 */ 0x101, 0x101, 0x101, 0x101, 0x101, 0x101, 0x101, 0x101,
        /* 60 */     0,     0,     0,     0,     0,     0,     0,     0,
        /* 68 */     0,     0,     0,     0,     0,     0,     0,     0,
        /* 70 */     0,     0,     0,     0,     0,     0,     0,     0,
        /* 78 */     0,     0,     0,     0,     0,     0,     0,     0,
        /* 80 */ 0x007, 0x007, 0x007, 0x007, 0x006, 0x006, 0x007, 0x007,
        /* 88 */ 0x007, 0x007, 0x002, 0x002, 0x003, 0x003, 0x007, 0x003,
        /* 90 */     0,     0,     0,     0,     0,     0,     0,     0,
        /* 98 */     0, 0x001, 0x211,     0, 0x081, 0x101,     0, 0x001,
        /* A0 */     0,     0,     0,     0, 0x001, 0x001, 0x001, 0x001,
        /* A8 */ 0x010, 0x030, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001,
        /* B0 */ 0x001, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001,
        /* B8 */ 0x001, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001,
        /* C0 */ 0x011, 0x041, 0x011, 0x041, 0x007, 0x007, 0x003, 0x003,
        /* C8 */ 0x011, 0x001, 0x011, 0x001, 0x001, 0x011, 0x001, 0x001,
        /* D0 */ 0x007, 0x007, 0x007, 0x007, 0x011, 0x011, 0x001, 0x001,
        /* D8 */ 0x007, 0x007, 0x007, 0x007, 0x007, 0x007, 0x007, 0x007,
        /* E0 */ 0x401, 0x401, 0x401, 0x401, 0x011, 0x011, 0x011, 0x011,
        /* E8 */ 0x211, 0x211, 0x211,     0, 0x101, 0x101, 0x001, 0x001,
        /* F0 */     0,     0,     0,     0,     0,     0, 0x008, 0x008,
        /* F8 */     0,     0,     0,     0,     0,     0, 0x007, 0x807,
    };

    // Intel 8086 Family User's Manual, October 1979, tables 2-20 and 2-21.
    // These are execution-unit budgets for prefetched instructions. Memory forms
    // also use the addressing clocks and the bus adds unaligned/narrow word transfers.
    static final int[] REGISTER_CLOCKS = {
        /* 00 */  3,  3,  3,  3,  4,  4, 10,  8,  3,  3,  3,  3,  4,  4, 10,  8,
        /* 10 */  3,  3,  3,  3,  4,  4, 10,  8,  3,  3,  3,  3,  4,  4, 10,  8,
        /* 20 */  3,  3,  3,  3,  4,  4,  0,  4,  3,  3,  3,  3,  4,  4,  0,  4,
        /* 30 */  3,  3,  3,  3,  4,  4,  0,  0,  3,  3,  3,  3,  4,  4,  0,  0,
        /* 40 */  2,  2,  2,  2,  2,  2,  2,  2,  2,  2,  2,  2,  2,  2,  2,  2,
        /* 50 */ 11, 11, 11, 11, 11, 11, 11, 11,  8,  8,  8,  8,  8,  8,  8,  8,
        /* 60 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* 70 */  4,  4,  4,  4,  4,  4,  4,  4,  4,  4,  4,  4,  4,  4,  4,  4,
        /* 80 */  0,  4,  0,  0,  3,  3,  0,  0,  0,  0,  2,  2,  2,  0,  2,  8,
        /* 90 */  3,  3,  3,  3,  3,  3,  3,  3,  2,  0, 28,  3, 10,  8,  4,  0,
        /* A0 */ 10, 10, 10, 10, 18, 18, 22, 22,  4,  4, 11, 11, 12, 12, 15, 15,
        /* B0 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* C0 */  0,  0, 12,  8,  0,  0,  4,  4,  0,  0, 17, 18,  0,  0,  0, 24,
        /* D0 */  0,  0,  0,  0,  0,  0,  2,  0,  2,  2,  2,  2,  2,  2,  2,  2,
        /* E0 */  5,  6,  5,  6, 10, 10, 10, 10, 19, 15, 15, 15,  8,  8,  8,  8,
        /* F0 */  0,  0,  0,  0,  2,  2,  0,  0,  2,  2,  2,  2,  2,  2,  0,  0,
    };

    static final int[] MEMORY_CLOCKS = {
        /* 00 */ 16, 16,  9,  9,  0,  0,  0,  0, 16, 16,  9,  9,  0,  0,  0,  0,
        /* 10 */ 16, 16,  9,  9,  0,  0,  0,  0, 16, 16,  9,  9,  0,  0,  0,  0,
        /* 20 */ 16, 16,  9,  9,  0,  0,  0,  0, 16, 16,  9,  9,  0,  0,  0,  0,
        /* 30 */ 16, 16,  9,  9,  0,  0,  0,  0,  9,  9,  9,  9,  0,  0,  0,  0,
        /* 40 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* 50 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* 60 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* 70 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* 80 */  0, 17,  0,  0,  9,  9,  0,  0,  0,  0,  8,  8,  9,  0,  8, 17,
        /* 90 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* A0 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* B0 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* C0 */  0,  0,  0,  0, 16, 16, 10, 10,  0,  0,  0,  0,  0,  0,  0,  0,
        /* D0 */  0,  0,  0,  0,  0,  0,  0,  0,  8,  8,  8,  8,  8,  8,  8,  8,
        /* E0 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* F0 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
    };

    static final int[] EFFECTIVE_CLOCKS = {7, 8, 8, 7, 5, 5, 5, 5};
    static final int[] EFFECTIVE_BASE = {3, 3, 5, 5, 6, 7, 5, 3};
    static final int[] EFFECTIVE_INDEX = {6, 7, 6, 7, -1, -1, -1, -1};
    static final int[] DISPLACEMENT_DECODE_CLOCKS = {6, 7, 7, 6, 4, 4, 4, 4};

    static final int[] UNARY_BYTE_CLOCKS = {5, 5, 3, 3, 70, 80, 80, 101};
    static final int[] UNARY_WORD_CLOCKS = {5, 5, 3, 3, 118, 128, 144, 165};
    // Indexed by the accumulator and source signs for the IMUL microcode.
    static final int[] SIGNED_MULTIPLY_CLOCKS = {0, 11, 14, 1};
    // MOVS, CMPS, TEST (unused), STOS, LODS, SCAS. Bus transfers are counted separately.
    static final int[] STRING_FIRST_TRANSFER = {5, 6, 0, 5, 5, 7};
    static final int[] STRING_FINISH = {2, 4, 0, 2, 3, 4};
    static final int[] REPEAT_FIRST_TRANSFER = {12, 13, 0, 12, 12, 14};
    static final int[] REPEAT_NEXT_ITERATION = {6, 10, 0, 6, 9, 11};
    static final int[] REPEAT_FINISH = {3, 6, 0, 3, 6, 6};
    // Clocks from consuming the displacement through the next opcode, with the branch prefetched.
    static final int[] LOOP_TAKEN_CLOCKS = {17, 17, 13, 17};
    static final int[] LOOP_FALLTHROUGH_CLOCKS = {2, 2, 1, 2};

    // Bits 0 through 15 select Jcc opcodes. The index is OF:SF:ZF:PF:CF.
    static final int[] CONDITIONS = {
        0xaaaa, 0xaa66, 0xa6aa, 0xa666, 0x6a5a, 0x6a56, 0x665a, 0x6656,
        0x59aa, 0x5966, 0x55aa, 0x5566, 0x595a, 0x5956, 0x555a, 0x5556,
        0x5aa9, 0x5a65, 0x56a9, 0x5665, 0x5a59, 0x5a55, 0x5659, 0x5655,
        0xa9a9, 0xa965, 0xa5a9, 0xa565, 0x6959, 0x6955, 0x6559, 0x6555,
    };

    // Low bits give the immediate length. MOD_RM marks instructions with a ModR/M byte.
    static final int MOD_RM = 8;
    static final int[] ENCODING = {
        /* 00 */  8,  8,  8,  8,  1,  2,  0,  0,  8,  8,  8,  8,  1,  2,  0,  0,
        /* 10 */  8,  8,  8,  8,  1,  2,  0,  0,  8,  8,  8,  8,  1,  2,  0,  0,
        /* 20 */  8,  8,  8,  8,  1,  2,  0,  0,  8,  8,  8,  8,  1,  2,  0,  0,
        /* 30 */  8,  8,  8,  8,  1,  2,  0,  0,  8,  8,  8,  8,  1,  2,  0,  0,
        /* 40 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* 50 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* 60 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,
        /* 70 */  1,  1,  1,  1,  1,  1,  1,  1,  1,  1,  1,  1,  1,  1,  1,  1,
        /* 80 */  9, 10,  9,  9,  8,  8,  8,  8,  8,  8,  8,  8,  8,  8,  8,  8,
        /* 90 */  0,  0,  0,  0,  0,  0,  0,  0,  0,  0,  4,  0,  0,  0,  0,  0,
        /* A0 */  2,  2,  2,  2,  0,  0,  0,  0,  1,  2,  0,  0,  0,  0,  0,  0,
        /* B0 */  1,  1,  1,  1,  1,  1,  1,  1,  2,  2,  2,  2,  2,  2,  2,  2,
        /* C0 */  0,  0,  2,  0,  8,  8,  9, 10,  0,  0,  2,  0,  0,  1,  0,  0,
        /* D0 */  8,  8,  8,  8,  1,  1,  0,  0,  8,  8,  8,  8,  8,  8,  8,  8,
        /* E0 */  1,  1,  1,  1,  1,  1,  1,  1,  2,  2,  4,  1,  0,  0,  0,  0,
        /* F0 */  0,  0,  0,  0,  0,  0,  8,  8,  0,  0,  0,  0,  0,  0,  8,  8,
    };

    static {
        for (int opcode = 0x60; opcode < 0x80; opcode++) OPCODE_TIMING[opcode] |= SHORT_BRANCH;
        OPCODE_TIMING[0xeb] |= SHORT_BRANCH;
        for (int opcode = 0xa0; opcode <= 0xa3; opcode++) OPCODE_TIMING[opcode] |= TWO_CLOCK_DECODE;
    }

    private EmulatorTables() { }
}
