/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086;

final class DispatchTables {
    @FunctionalInterface
    interface Operation {
        void run(EmulatorEngine engine, boolean word, int instructionStart);
    }

    /** One handler per opcode, in encoding order. Prefixes are consumed before dispatch. */
    static final Operation[] OPCODES = {
        /* 00 */ EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM,
        /* 04 */ EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_PUSH_SEG, EmulatorEngine::I_POP_SEG,
        /* 08 */ EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM,
        /* 0C */ EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_PUSH_SEG, EmulatorEngine::I_POP_SEG,
        /* 10 */ EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM,
        /* 14 */ EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_PUSH_SEG, EmulatorEngine::I_POP_SEG,
        /* 18 */ EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM,
        /* 1C */ EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_PUSH_SEG, EmulatorEngine::I_POP_SEG,
        /* 20 */ EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM,
        /* 24 */ EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_INVALID, EmulatorEngine::I_DAA,
        /* 28 */ EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM,
        /* 2C */ EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_INVALID, EmulatorEngine::I_DAS,
        /* 30 */ EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM,
        /* 34 */ EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_INVALID, EmulatorEngine::I_AAA,
        /* 38 */ EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM, EmulatorEngine::I_ALU_REG_RM,
        /* 3C */ EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_ALU_ACC_IMM, EmulatorEngine::I_INVALID, EmulatorEngine::I_AAS,
        /* 40 */ EmulatorEngine::I_INC_REG, EmulatorEngine::I_INC_REG, EmulatorEngine::I_INC_REG, EmulatorEngine::I_INC_REG,
        /* 44 */ EmulatorEngine::I_INC_REG, EmulatorEngine::I_INC_REG, EmulatorEngine::I_INC_REG, EmulatorEngine::I_INC_REG,
        /* 48 */ EmulatorEngine::I_DEC_REG, EmulatorEngine::I_DEC_REG, EmulatorEngine::I_DEC_REG, EmulatorEngine::I_DEC_REG,
        /* 4C */ EmulatorEngine::I_DEC_REG, EmulatorEngine::I_DEC_REG, EmulatorEngine::I_DEC_REG, EmulatorEngine::I_DEC_REG,
        /* 50 */ EmulatorEngine::I_PUSH, EmulatorEngine::I_PUSH, EmulatorEngine::I_PUSH, EmulatorEngine::I_PUSH,
        /* 54 */ EmulatorEngine::I_PUSH, EmulatorEngine::I_PUSH, EmulatorEngine::I_PUSH, EmulatorEngine::I_PUSH,
        /* 58 */ EmulatorEngine::I_POP, EmulatorEngine::I_POP, EmulatorEngine::I_POP, EmulatorEngine::I_POP,
        /* 5C */ EmulatorEngine::I_POP, EmulatorEngine::I_POP, EmulatorEngine::I_POP, EmulatorEngine::I_POP,
        /* 60 */ EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID,
        /* 64 */ EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID,
        /* 68 */ EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID,
        /* 6C */ EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID,
        /* 70 */ EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND,
        /* 74 */ EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND,
        /* 78 */ EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND,
        /* 7C */ EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND, EmulatorEngine::I_JMP_COND,
        /* 80 */ EmulatorEngine::I_ALU_RM_IMM, EmulatorEngine::I_ALU_RM_IMM, EmulatorEngine::I_ALU_RM_IMM, EmulatorEngine::I_ALU_RM_IMM,
        /* 84 */ EmulatorEngine::I_TEST_RM_REG, EmulatorEngine::I_TEST_RM_REG, EmulatorEngine::I_XCHG_RM_REG, EmulatorEngine::I_XCHG_RM_REG,
        /* 88 */ EmulatorEngine::I_MOV_RM_REG, EmulatorEngine::I_MOV_RM_REG, EmulatorEngine::I_MOV_REG_RM, EmulatorEngine::I_MOV_REG_RM,
        /* 8C */ EmulatorEngine::I_MOV_RM_SEG, EmulatorEngine::I_LEA, EmulatorEngine::I_MOV_SEG_RM, EmulatorEngine::I_POP_RM,
        /* 90 */ EmulatorEngine::I_NOP, EmulatorEngine::I_XCHG, EmulatorEngine::I_XCHG, EmulatorEngine::I_XCHG,
        /* 94 */ EmulatorEngine::I_XCHG, EmulatorEngine::I_XCHG, EmulatorEngine::I_XCHG, EmulatorEngine::I_XCHG,
        /* 98 */ EmulatorEngine::I_CBW, EmulatorEngine::I_CWD, EmulatorEngine::I_CALL_FAR_IMM, EmulatorEngine::I_NOP,
        /* 9C */ EmulatorEngine::I_PUSHF, EmulatorEngine::I_POPF, EmulatorEngine::I_SAHF, EmulatorEngine::I_LAHF,
        /* A0 */ EmulatorEngine::I_MOV_ACC_MEM, EmulatorEngine::I_MOV_ACC_MEM, EmulatorEngine::I_MOV_MEM_ACC, EmulatorEngine::I_MOV_MEM_ACC,
        /* A4 */ EmulatorEngine::I_STRING, EmulatorEngine::I_STRING, EmulatorEngine::I_STRING, EmulatorEngine::I_STRING,
        /* A8 */ EmulatorEngine::I_TEST_ACC_IMM, EmulatorEngine::I_TEST_ACC_IMM, EmulatorEngine::I_STRING, EmulatorEngine::I_STRING,
        /* AC */ EmulatorEngine::I_STRING, EmulatorEngine::I_STRING, EmulatorEngine::I_STRING, EmulatorEngine::I_STRING,
        /* B0 */ EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM,
        /* B4 */ EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM,
        /* B8 */ EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM,
        /* BC */ EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM, EmulatorEngine::I_MOV_REG_IMM,
        /* C0 */ EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_RET, EmulatorEngine::I_RET,
        /* C4 */ EmulatorEngine::I_LOAD_FAR_POINTER, EmulatorEngine::I_LOAD_FAR_POINTER, EmulatorEngine::I_MOV_RM_IMM, EmulatorEngine::I_MOV_RM_IMM,
        /* C8 */ EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_RET, EmulatorEngine::I_RET,
        /* CC */ EmulatorEngine::I_INT3, EmulatorEngine::I_INT, EmulatorEngine::I_INTO, EmulatorEngine::I_IRET,
        /* D0 */ EmulatorEngine::I_SHIFT, EmulatorEngine::I_SHIFT, EmulatorEngine::I_SHIFT, EmulatorEngine::I_SHIFT,
        /* D4 */ EmulatorEngine::I_AAM, EmulatorEngine::I_AAD, EmulatorEngine::I_SALC, EmulatorEngine::I_XLAT,
        /* D8 */ EmulatorEngine::I_ESC, EmulatorEngine::I_ESC, EmulatorEngine::I_ESC, EmulatorEngine::I_ESC,
        /* DC */ EmulatorEngine::I_ESC, EmulatorEngine::I_ESC, EmulatorEngine::I_ESC, EmulatorEngine::I_ESC,
        /* E0 */ EmulatorEngine::I_LOOP, EmulatorEngine::I_LOOP, EmulatorEngine::I_LOOP, EmulatorEngine::I_JCXZ,
        /* E4 */ EmulatorEngine::I_IN, EmulatorEngine::I_IN, EmulatorEngine::I_OUT, EmulatorEngine::I_OUT,
        /* E8 */ EmulatorEngine::I_CALL, EmulatorEngine::I_JMP_NEAR, EmulatorEngine::I_JMP_FAR, EmulatorEngine::I_JMP_SHORT,
        /* EC */ EmulatorEngine::I_IN, EmulatorEngine::I_IN, EmulatorEngine::I_OUT, EmulatorEngine::I_OUT,
        /* F0 */ EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID, EmulatorEngine::I_INVALID,
        /* F4 */ EmulatorEngine::I_HLT, EmulatorEngine::I_CMC, EmulatorEngine::I_UNARY, EmulatorEngine::I_UNARY,
        /* F8 */ EmulatorEngine::I_CLC, EmulatorEngine::I_STC, EmulatorEngine::I_CLI, EmulatorEngine::I_STI,
        /* FC */ EmulatorEngine::I_CLD, EmulatorEngine::I_STD, EmulatorEngine::I_CONTROL, EmulatorEngine::I_CONTROL,
    };

    private DispatchTables() { }
}
