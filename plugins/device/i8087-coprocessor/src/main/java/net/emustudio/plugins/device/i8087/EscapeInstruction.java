/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import static net.emustudio.plugins.device.i8087.EscapeInstruction.Format.*;
import static net.emustudio.plugins.device.i8087.EscapeInstruction.Operation.*;

/**
 * Documented Intel 8087 ESC encodings and operand sizes.
 */
final class EscapeInstruction {
    // Tables are indexed by the ModR/M reg field, and the D9 table also by the r/m field.
    private static final Operation[] ARITHMETIC = {ADD, MUL, COMPARE, COMPARE_POP, SUB, SUB_REVERSE, DIV, DIV_REVERSE};
    private static final Operation[] REVERSED_ARITHMETIC = {ADD, MUL, null, null, SUB_REVERSE, SUB, DIV_REVERSE, DIV};
    private static final Operation[] DD_REGISTER = {FREE, null, STORE, STORE_POP, null, null, null, null};
    private static final Operation[] DB_E0 = {ENABLE_INTERRUPTS, DISABLE_INTERRUPTS, CLEAR, INITIALIZE, null, null, null, null};
    private static final Operation[][] D9_REGISTER = {
            {LOAD, LOAD, LOAD, LOAD, LOAD, LOAD, LOAD, LOAD},
            {EXCHANGE, EXCHANGE, EXCHANGE, EXCHANGE, EXCHANGE, EXCHANGE, EXCHANGE, EXCHANGE},
            {NOP, null, null, null, null, null, null, null},
            new Operation[8],
            {CHANGE_SIGN, ABS, null, null, TEST, EXAMINE, null, null},
            {CONSTANT, CONSTANT, CONSTANT, CONSTANT, CONSTANT, CONSTANT, CONSTANT, null},
            {EXPONENT, LOG, TAN, ATAN, EXTRACT, null, DECREMENT_TOP, INCREMENT_TOP},
            {REMAINDER, LOG_PLUS_ONE, SQRT, null, ROUND, SCALE, null, null}
    };
    // Memory forms of opcodes D8 to DF.
    private static final EscapeInstruction[][] MEMORY = {
            arithmetic(REAL32),
            {memory(LOAD, REAL32), null, memory(STORE, REAL32), memory(STORE_POP, REAL32),
                    memory(LOAD_ENV, ENVIRONMENT), memory(LOAD_CONTROL, WORD), memory(STORE_ENV, ENVIRONMENT),
                    memory(STORE_CONTROL, WORD)},
            arithmetic(INT32),
            {memory(LOAD, INT32), null, memory(STORE, INT32), memory(STORE_POP, INT32),
                    null, memory(LOAD, REAL80), null, memory(STORE_POP, REAL80)},
            arithmetic(REAL64),
            {memory(LOAD, REAL64), null, memory(STORE, REAL64), memory(STORE_POP, REAL64),
                    memory(RESTORE, STATE), null, memory(SAVE, STATE), memory(STORE_STATUS, WORD)},
            arithmetic(INT16),
            {memory(LOAD, INT16), null, memory(STORE, INT16), memory(STORE_POP, INT16),
                    memory(LOAD, BCD), memory(LOAD, INT64), memory(STORE_POP, BCD), memory(STORE_POP, INT64)}
    };
    final Operation operation;
    final Format format;
    final int register;
    final boolean registerDestination, pop, readsMemory, writesMemory;
    private EscapeInstruction(Operation operation, Format format, int register, boolean registerDestination, boolean pop) {
        this.operation = operation;
        this.format = format;
        this.register = register;
        this.registerDestination = registerDestination;
        this.pop = pop;
        readsMemory = format.size != 0 && !operation.stores();
        writesMemory = format.size != 0 && operation.stores();
    }

    static EscapeInstruction decode(int opcode, int modRm) {
        if ((opcode & 0xf8) != 0xd8) return null;
        int group = (modRm >>> 3) & 7;
        if (modRm < 0xc0) return MEMORY[opcode & 7][group];
        int register = modRm & 7;
        switch (opcode) {
            case 0xd8:
                return register(ARITHMETIC[group], register, false, false);
            case 0xd9:
                return register(D9_REGISTER[group][register], register, false, false);
            case 0xdb:
                return register(group == 4 ? DB_E0[register] : null, register, false, false);
            case 0xdc:
                return register(REVERSED_ARITHMETIC[group], register, true, false);
            case 0xdd:
                return register(DD_REGISTER[group], register, false, false);
            case 0xde:
                return register(modRm == 0xd9 ? COMPARE_POP_TWICE : REVERSED_ARITHMETIC[group], register, true, true);
            default:
                return null;
        }
    }

    private static EscapeInstruction register(Operation operation, int register, boolean destination, boolean pop) {
        return operation == null ? null : new EscapeInstruction(operation, REGISTER, register, destination, pop);
    }

    private static EscapeInstruction memory(Operation operation, Format format) {
        return new EscapeInstruction(operation, format, 0, false, false);
    }

    private static EscapeInstruction[] arithmetic(Format format) {
        EscapeInstruction[] forms = new EscapeInstruction[8];
        for (int group = 0; group < 8; group++) forms[group] = memory(ARITHMETIC[group], format);
        return forms;
    }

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

        Operation(int clocks) {
            this.clocks = clocks;
        }

        boolean control() {
            return ordinal() >= ENABLE_INTERRUPTS.ordinal();
        }

        boolean stores() {
            return this == STORE || this == STORE_POP || this == STORE_ENV || this == STORE_CONTROL
                    || this == SAVE || this == STORE_STATUS;
        }
    }

    enum Format {
        REGISTER(0), REAL32(4), REAL64(8), REAL80(10), INT16(2), INT32(4), INT64(8),
        BCD(10), WORD(2), ENVIRONMENT(14), STATE(94);

        final int size;

        Format(int size) {
            this.size = size;
        }
    }
}
