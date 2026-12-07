/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

/** Documented Intel 8087 ESC encodings and operand sizes. */
final class EscapeInstruction {
    enum Operation {
        ADD(75), MUL(130), COMPARE(45), COMPARE_POP(45), SUB(75), SUB_REVERSE(75), DIV(195), DIV_REVERSE(195),
        LOAD(20), EXCHANGE(18), STORE(35), STORE_POP(35), FREE(18), COMPARE_POP_TWICE(45),
        NOP(10), CHANGE_SIGN(20), ABS(20), TEST(35), EXAMINE(20), CONSTANT(20),
        EXPONENT(310), LOG(500), TAN(250), ATAN(400), EXTRACT(35), DECREMENT_TOP(20), INCREMENT_TOP(20),
        REMAINDER(125), LOG_PLUS_ONE(450), SQRT(200), ROUND(35), SCALE(35),
        ENABLE_INTERRUPTS(10), DISABLE_INTERRUPTS(10), CLEAR(10), INITIALIZE(10),
        LOAD_ENV(30), LOAD_CONTROL(15), STORE_ENV(30), STORE_CONTROL(15), RESTORE(50), SAVE(50), STORE_STATUS(15);

        // Approximate execution latency. The host bus accounts for memory transfers separately.
        final int clocks;

        Operation(int clocks) { this.clocks = clocks; }

        boolean control() { return ordinal() >= ENABLE_INTERRUPTS.ordinal(); }
    }

    enum Format {
        REGISTER(0), REAL32(4), REAL64(8), REAL80(10), INT16(2), INT32(4), INT64(8),
        BCD(10), WORD(2), ENVIRONMENT(14), STATE(94);

        final int size;

        Format(int size) { this.size = size; }
    }

    private static final Operation[] ARITHMETIC = {
            Operation.ADD, Operation.MUL, Operation.COMPARE, Operation.COMPARE_POP,
            Operation.SUB, Operation.SUB_REVERSE, Operation.DIV, Operation.DIV_REVERSE
    };
    private static final Operation[] REVERSED_ARITHMETIC = {
            Operation.ADD, Operation.MUL, null, null,
            Operation.SUB_REVERSE, Operation.SUB, Operation.DIV_REVERSE, Operation.DIV
    };
    private static final Operation[] MISCELLANEOUS = {
            Operation.EXPONENT, Operation.LOG, Operation.TAN, Operation.ATAN,
            Operation.EXTRACT, null, Operation.DECREMENT_TOP, Operation.INCREMENT_TOP,
            Operation.REMAINDER, Operation.LOG_PLUS_ONE, Operation.SQRT, null,
            Operation.ROUND, Operation.SCALE, null, null
    };
    private static final Operation[] CONTROL = {
            Operation.ENABLE_INTERRUPTS, Operation.DISABLE_INTERRUPTS, Operation.CLEAR, Operation.INITIALIZE
    };

    final Operation operation;
    final Format format;
    final int register;
    final boolean registerDestination;
    final boolean pop;

    private EscapeInstruction(Operation operation, Format format, int register, boolean registerDestination, boolean pop) {
        this.operation = operation;
        this.format = format;
        this.register = register;
        this.registerDestination = registerDestination;
        this.pop = pop;
    }

    boolean readsMemory() {
        switch (operation) {
            case STORE: case STORE_POP: case STORE_ENV: case STORE_CONTROL: case SAVE: case STORE_STATUS:
                return false;
            default:
                return format.size != 0;
        }
    }

    static EscapeInstruction decode(int opcode, int modRm) {
        if (modRm < 0xc0) return memory(opcode, (modRm >>> 3) & 7);
        int group = (modRm >>> 3) & 7;
        int register = modRm & 7;
        switch (opcode) {
            case 0xd8: return registers(ARITHMETIC[group], register, false, false);
            case 0xd9: return miscellaneous(modRm, register);
            case 0xdb: return modRm >= 0xe0 && modRm <= 0xe3 ? registers(CONTROL[register], 0, false, false) : null;
            case 0xdc: return registers(REVERSED_ARITHMETIC[group], register, true, false);
            case 0xdd:
                if (group == 0) return registers(Operation.FREE, register, false, false);
                if (group == 2 || group == 3) {
                    return registers(group == 2 ? Operation.STORE : Operation.STORE_POP, register, false, false);
                }
                return null;
            case 0xde:
                if (modRm == 0xd9) return registers(Operation.COMPARE_POP_TWICE, 1, false, false);
                return registers(REVERSED_ARITHMETIC[group], register, true, true);
            default: return null;
        }
    }

    private static EscapeInstruction miscellaneous(int modRm, int register) {
        if (modRm < 0xc8) return registers(Operation.LOAD, register, false, false);
        if (modRm < 0xd0) return registers(Operation.EXCHANGE, register, false, false);
        if (modRm >= 0xe8 && modRm <= 0xee) return registers(Operation.CONSTANT, register, false, false);
        if (modRm >= 0xf0) return registers(MISCELLANEOUS[modRm & 15], 0, false, false);
        switch (modRm) {
            case 0xd0: return registers(Operation.NOP, 0, false, false);
            case 0xe0: return registers(Operation.CHANGE_SIGN, 0, false, false);
            case 0xe1: return registers(Operation.ABS, 0, false, false);
            case 0xe4: return registers(Operation.TEST, 0, false, false);
            case 0xe5: return registers(Operation.EXAMINE, 0, false, false);
            default: return null;
        }
    }

    private static EscapeInstruction registers(Operation op, int register, boolean destination, boolean pop) {
        return op == null ? null : new EscapeInstruction(op, Format.REGISTER, register, destination, pop);
    }

    private static EscapeInstruction memory(int opcode, int group) {
        switch (opcode) {
            case 0xd8: return memory(ARITHMETIC[group], Format.REAL32);
            case 0xda: return memory(ARITHMETIC[group], Format.INT32);
            case 0xdc: return memory(ARITHMETIC[group], Format.REAL64);
            case 0xde: return memory(ARITHMETIC[group], Format.INT16);
            case 0xd9:
                switch (group) {
                    case 4: return memory(Operation.LOAD_ENV, Format.ENVIRONMENT);
                    case 5: return memory(Operation.LOAD_CONTROL, Format.WORD);
                    case 6: return memory(Operation.STORE_ENV, Format.ENVIRONMENT);
                    case 7: return memory(Operation.STORE_CONTROL, Format.WORD);
                    default: return transfer(group, Format.REAL32);
                }
            case 0xdb:
                if (group == 5) return memory(Operation.LOAD, Format.REAL80);
                if (group == 7) return memory(Operation.STORE_POP, Format.REAL80);
                return transfer(group, Format.INT32);
            case 0xdd:
                switch (group) {
                    case 4: return memory(Operation.RESTORE, Format.STATE);
                    case 6: return memory(Operation.SAVE, Format.STATE);
                    case 7: return memory(Operation.STORE_STATUS, Format.WORD);
                    default: return transfer(group, Format.REAL64);
                }
            case 0xdf:
                switch (group) {
                    case 4: return memory(Operation.LOAD, Format.BCD);
                    case 5: return memory(Operation.LOAD, Format.INT64);
                    case 6: return memory(Operation.STORE_POP, Format.BCD);
                    case 7: return memory(Operation.STORE_POP, Format.INT64);
                    default: return transfer(group, Format.INT16);
                }
            default: return null;
        }
    }

    private static EscapeInstruction transfer(int group, Format format) {
        switch (group) {
            case 0: return memory(Operation.LOAD, format);
            case 2: return memory(Operation.STORE, format);
            case 3: return memory(Operation.STORE_POP, format);
            default: return null;
        }
    }

    private static EscapeInstruction memory(Operation op, Format format) {
        return new EscapeInstruction(op, format, 0, false, false);
    }
}
