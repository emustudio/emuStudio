/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import java.util.Arrays;

final class DispatchTables {
    /**
     * One handler per opcode, in encoding order. Prefixes are consumed before dispatch.
     */
    static final Operation[] OPCODES = createOpcodes();
    /**
     * FE opcode extensions, indexed by the ModR/M reg field.
     */
    static final Operation[] CONTROL_BYTE = {
            EmulatorEngine::I_INC_RM, EmulatorEngine::I_DEC_RM, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID,
            EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID,
    };
    /**
     * FF opcode extensions, indexed by the ModR/M reg field.
     */
    static final Operation[] CONTROL_WORD = {
            EmulatorEngine::I_INC_RM, EmulatorEngine::I_DEC_RM, EmulatorEngine::I_CALL_RM, EmulatorEngine::I_CALL_FAR_RM,
            EmulatorEngine::I_JMP_RM, EmulatorEngine::I_JMP_FAR_RM, EmulatorEngine::I_PUSH_RM, EmulatorEngine::I_INVALID,
    };

    private DispatchTables() {
    }

    private static Operation[] createOpcodes() {
        Operation[] handlers = new Operation[256];
        fill(handlers, 0, handlers.length, EmulatorEngine::I_INVALID);
        for (int base = 0x00; base < 0x40; base += 8) {
            fill(handlers, base, base + 4, EmulatorEngine::I_ALU_REG_RM);
            fill(handlers, base + 4, base + 6, EmulatorEngine::I_ALU_ACC_IMM);
        }
        for (int base = 0x00; base < 0x20; base += 8) {
            set(handlers, base + 6, EmulatorEngine::I_PUSH_SEG, EmulatorEngine::I_POP_SEG);
        }
        handlers[0x27] = EmulatorEngine::I_DAA;
        handlers[0x2f] = EmulatorEngine::I_DAS;
        handlers[0x37] = EmulatorEngine::I_AAA;
        handlers[0x3f] = EmulatorEngine::I_AAS;
        fill(handlers, 0x40, 0x48, EmulatorEngine::I_INC_REG);
        fill(handlers, 0x48, 0x50, EmulatorEngine::I_DEC_REG);
        fill(handlers, 0x50, 0x58, EmulatorEngine::I_PUSH);
        fill(handlers, 0x58, 0x60, EmulatorEngine::I_POP);
        fill(handlers, 0x70, 0x80, EmulatorEngine::I_JMP_COND);
        fill(handlers, 0x80, 0x84, EmulatorEngine::I_ALU_RM_IMM);
        fill(handlers, 0x84, 0x86, EmulatorEngine::I_TEST_RM_REG);
        fill(handlers, 0x86, 0x88, EmulatorEngine::I_XCHG_RM_REG);
        fill(handlers, 0x88, 0x8a, EmulatorEngine::I_MOV_RM_REG);
        fill(handlers, 0x8a, 0x8c, EmulatorEngine::I_MOV_REG_RM);
        set(handlers, 0x8c, EmulatorEngine::I_MOV_RM_SEG, EmulatorEngine::I_LEA,
                EmulatorEngine::I_MOV_SEG_RM, EmulatorEngine::I_POP_RM);
        handlers[0x90] = EmulatorEngine::I_NOP;
        fill(handlers, 0x91, 0x98, EmulatorEngine::I_XCHG);
        set(handlers, 0x98, EmulatorEngine::I_CBW, EmulatorEngine::I_CWD, EmulatorEngine::I_CALL_FAR_IMM,
                EmulatorEngine::I_WAIT, EmulatorEngine::I_PUSHF, EmulatorEngine::I_POPF,
                EmulatorEngine::I_SAHF, EmulatorEngine::I_LAHF);
        fill(handlers, 0xa0, 0xa2, EmulatorEngine::I_MOV_ACC_MEM);
        fill(handlers, 0xa2, 0xa4, EmulatorEngine::I_MOV_MEM_ACC);
        fill(handlers, 0xa4, 0xa8, EmulatorEngine::I_STRING);
        fill(handlers, 0xa8, 0xaa, EmulatorEngine::I_TEST_ACC_IMM);
        fill(handlers, 0xaa, 0xb0, EmulatorEngine::I_STRING);
        fill(handlers, 0xb0, 0xc0, EmulatorEngine::I_MOV_REG_IMM);
        fill(handlers, 0xc2, 0xc4, EmulatorEngine::I_RET);
        fill(handlers, 0xc4, 0xc6, EmulatorEngine::I_LOAD_FAR_POINTER);
        fill(handlers, 0xc6, 0xc8, EmulatorEngine::I_MOV_RM_IMM);
        fill(handlers, 0xca, 0xcc, EmulatorEngine::I_RET);
        set(handlers, 0xcc, EmulatorEngine::I_INT3, EmulatorEngine::I_INT, EmulatorEngine::I_INTO, EmulatorEngine::I_IRET);
        fill(handlers, 0xd0, 0xd4, EmulatorEngine::I_SHIFT);
        set(handlers, 0xd4, EmulatorEngine::I_AAM, EmulatorEngine::I_AAD, EmulatorEngine::I_SALC, EmulatorEngine::I_XLAT);
        fill(handlers, 0xd8, 0xe0, EmulatorEngine::I_ESC);
        fill(handlers, 0xe0, 0xe3, EmulatorEngine::I_LOOP);
        handlers[0xe3] = EmulatorEngine::I_JCXZ;
        for (int base : new int[]{0xe4, 0xec}) {
            set(handlers, base, EmulatorEngine::I_IN, EmulatorEngine::I_IN, EmulatorEngine::I_OUT, EmulatorEngine::I_OUT);
        }
        set(handlers, 0xe8, EmulatorEngine::I_CALL, EmulatorEngine::I_JMP_NEAR,
                EmulatorEngine::I_JMP_FAR, EmulatorEngine::I_JMP_SHORT);
        set(handlers, 0xf4, EmulatorEngine::I_HLT, EmulatorEngine::I_CMC, EmulatorEngine::I_UNARY,
                EmulatorEngine::I_UNARY, EmulatorEngine::I_CLC, EmulatorEngine::I_STC, EmulatorEngine::I_CLI,
                EmulatorEngine::I_STI, EmulatorEngine::I_CLD, EmulatorEngine::I_STD, EmulatorEngine::I_CONTROL_BYTE,
                EmulatorEngine::I_CONTROL_WORD);
        return handlers;
    }

    private static void fill(Operation[] handlers, int from, int to, Operation operation) {
        Arrays.fill(handlers, from, to, operation);
    }

    private static void set(Operation[] handlers, int opcode, Operation... operations) {
        System.arraycopy(operations, 0, handlers, opcode, operations.length);
    }

    @FunctionalInterface
    interface Operation {
        void run(EmulatorEngine engine, boolean word, int instructionStart);
    }
}
