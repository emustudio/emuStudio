/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.parser;

import org.junit.Test;

import static net.emustudio.plugins.compiler.asm.AsZ80Lexer.*;
import static net.emustudio.plugins.compiler.asm.z80.Utils.assertTokenTypes;
import static net.emustudio.plugins.compiler.asm.z80.Utils.assertTokenTypesIgnoreCase;

public class LexerTest {
    @Test
    public void testParseError1() {
        assertTokenTypes("B :", REG_B, WS, ERROR, EOF);
    }

    @Test
    public void testParseOpcodes() {
        assertTokenTypesIgnoreCase("ADC", OPCODE_Z80_ADC, EOF);
        assertTokenTypesIgnoreCase("ADD", OPCODE_Z80_ADD, EOF);
        assertTokenTypesIgnoreCase("AND", OPCODE_Z80_AND, EOF);
        assertTokenTypesIgnoreCase("BIT", OPCODE_Z80_BIT, EOF);
        assertTokenTypesIgnoreCase("CALL", OPCODE_Z80_CALL, EOF);
        assertTokenTypesIgnoreCase("CCF", OPCODE_Z80_CCF, EOF);
        assertTokenTypesIgnoreCase("CP", OPCODE_Z80_CP, EOF);
        assertTokenTypesIgnoreCase("CPD", OPCODE_Z80_CPD, EOF);
        assertTokenTypesIgnoreCase("CPDR", OPCODE_Z80_CPDR, EOF);
        assertTokenTypesIgnoreCase("CPI", OPCODE_Z80_CPI, EOF);
        assertTokenTypesIgnoreCase("CPIR", OPCODE_Z80_CPIR, EOF);
        assertTokenTypesIgnoreCase("CPL", OPCODE_Z80_CPL, EOF);
        assertTokenTypesIgnoreCase("DAA", OPCODE_Z80_DAA, EOF);
        assertTokenTypesIgnoreCase("DEC", OPCODE_Z80_DEC, EOF);
        assertTokenTypesIgnoreCase("DI", OPCODE_Z80_DI, EOF);
        assertTokenTypesIgnoreCase("DJNZ", OPCODE_Z80_DJNZ, EOF);
        assertTokenTypesIgnoreCase("EI", OPCODE_Z80_EI, EOF);
        assertTokenTypesIgnoreCase("EX", OPCODE_Z80_EX, EOF);
        assertTokenTypesIgnoreCase("EXX", OPCODE_Z80_EXX, EOF);
        assertTokenTypesIgnoreCase("HALT", OPCODE_Z80_HALT, EOF);
        assertTokenTypesIgnoreCase("IM", OPCODE_Z80_IM, EOF);
        assertTokenTypesIgnoreCase("IN", OPCODE_Z80_IN, EOF);
        assertTokenTypesIgnoreCase("INC", OPCODE_Z80_INC, EOF);
        assertTokenTypesIgnoreCase("IND", OPCODE_Z80_IND, EOF);
        assertTokenTypesIgnoreCase("INDR", OPCODE_Z80_INDR, EOF);
        assertTokenTypesIgnoreCase("INI", OPCODE_Z80_INI, EOF);
        assertTokenTypesIgnoreCase("INIR", OPCODE_Z80_INIR, EOF);
        assertTokenTypesIgnoreCase("JP", OPCODE_Z80_JP, EOF);  // condition
        assertTokenTypesIgnoreCase("JR", OPCODE_Z80_JR, EOF);  // condition
        assertTokenTypesIgnoreCase("LD", OPCODE_Z80_LD, EOF);
        assertTokenTypesIgnoreCase("LDD", OPCODE_Z80_LDD, EOF);
        assertTokenTypesIgnoreCase("LDDR", OPCODE_Z80_LDDR, EOF);
        assertTokenTypesIgnoreCase("LDI", OPCODE_Z80_LDI, EOF);
        assertTokenTypesIgnoreCase("LDIR", OPCODE_Z80_LDIR, EOF);
        assertTokenTypesIgnoreCase("NEG", OPCODE_Z80_NEG, EOF);
        assertTokenTypesIgnoreCase("NOP", OPCODE_Z80_NOP, EOF);
        assertTokenTypesIgnoreCase("OR", OPCODE_Z80_OR, EOF);
        assertTokenTypesIgnoreCase("OTDR", OPCODE_Z80_OTDR, EOF);
        assertTokenTypesIgnoreCase("OTIR", OPCODE_Z80_OTIR, EOF);
        assertTokenTypesIgnoreCase("OUT", OPCODE_Z80_OUT, EOF);
        assertTokenTypesIgnoreCase("OUTD", OPCODE_Z80_OUTD, EOF);
        assertTokenTypesIgnoreCase("OUTI", OPCODE_Z80_OUTI, EOF);
        assertTokenTypesIgnoreCase("POP", OPCODE_Z80_POP, EOF);
        assertTokenTypesIgnoreCase("PUSH", OPCODE_Z80_PUSH, EOF);
        assertTokenTypesIgnoreCase("RES", OPCODE_Z80_RES, EOF);
        assertTokenTypesIgnoreCase("RET", OPCODE_Z80_RET, EOF); // condition
        assertTokenTypesIgnoreCase("RETI", OPCODE_Z80_RETI, EOF);
        assertTokenTypesIgnoreCase("RETN", OPCODE_Z80_RETN, EOF);
        assertTokenTypesIgnoreCase("RL", OPCODE_Z80_RL, EOF);
        assertTokenTypesIgnoreCase("RLA", OPCODE_Z80_RLA, EOF);
        assertTokenTypesIgnoreCase("RLC", OPCODE_Z80_RLC, EOF);
        assertTokenTypesIgnoreCase("RLCA", OPCODE_Z80_RLCA, EOF);
        assertTokenTypesIgnoreCase("RLD", OPCODE_Z80_RLD, EOF);
        assertTokenTypesIgnoreCase("RR", OPCODE_Z80_RR, EOF);
        assertTokenTypesIgnoreCase("RRA", OPCODE_Z80_RRA, EOF);
        assertTokenTypesIgnoreCase("RRC", OPCODE_Z80_RRC, EOF);
        assertTokenTypesIgnoreCase("RRCA", OPCODE_Z80_RRCA, EOF);
        assertTokenTypesIgnoreCase("RRD", OPCODE_Z80_RRD, EOF);
        assertTokenTypesIgnoreCase("RST", OPCODE_Z80_RST, EOF);
        assertTokenTypesIgnoreCase("SBC", OPCODE_Z80_SBC, EOF);
        assertTokenTypesIgnoreCase("SCF", OPCODE_Z80_SCF, EOF);
        assertTokenTypesIgnoreCase("SET", OPCODE_Z80_SET, EOF);
        assertTokenTypesIgnoreCase("SLA", OPCODE_Z80_SLA, EOF);
        assertTokenTypesIgnoreCase("SRA", OPCODE_Z80_SRA, EOF);
        assertTokenTypesIgnoreCase("SLL", OPCODE_Z80_SLL, EOF);
        assertTokenTypesIgnoreCase("SRL", OPCODE_Z80_SRL, EOF);
        assertTokenTypesIgnoreCase("SUB", OPCODE_Z80_SUB, EOF);
        assertTokenTypesIgnoreCase("XOR", OPCODE_Z80_XOR, EOF);
    }

    @Test
    public void parseIm() {
        assertTokenTypesIgnoreCase("IM 0 0", OPCODE_Z80_IM, IM_WS, IM_0, WS, LIT_NUMBER, EOF);
        assertTokenTypesIgnoreCase("IM 0/1", OPCODE_Z80_IM, IM_WS, IM_01, EOF);
        assertTokenTypesIgnoreCase("IM 3 0", OPCODE_Z80_IM, IM_WS, LIT_NUMBER, WS, LIT_NUMBER, EOF);
    }

    @Test
    public void parseRet() {
        assertTokenTypesIgnoreCase("ret and", OPCODE_Z80_RET, COND_WS, OPCODE_Z80_AND, EOF);
        assertTokenTypesIgnoreCase("ret nz", OPCODE_Z80_RET, COND_WS, COND_NZ, EOF);
        assertTokenTypesIgnoreCase("ret c c", OPCODE_Z80_RET, COND_WS, COND_C, WS, REG_C, EOF);
        assertTokenTypesIgnoreCase("ret pe", OPCODE_Z80_RET, COND_WS, COND_PE, EOF);
        assertTokenTypesIgnoreCase("ret po", OPCODE_Z80_RET, COND_WS, COND_PO, EOF);
        assertTokenTypesIgnoreCase("ret p", OPCODE_Z80_RET, COND_WS, COND_P, EOF);
    }

    @Test
    public void parseJp() {
        assertTokenTypesIgnoreCase("jp c c", OPCODE_Z80_JP, COND_WS, COND_C, WS, REG_C, EOF);
        assertTokenTypesIgnoreCase("jp hl", OPCODE_Z80_JP, COND_WS, REG_HL, EOF);
    }

    @Test
    public void parseCall() {
        assertTokenTypesIgnoreCase("call pe!", OPCODE_Z80_CALL, COND_WS, COND_PE, ERROR, EOF);
        assertTokenTypesIgnoreCase("call pet", OPCODE_Z80_CALL, COND_WS, ID_IDENTIFIER, EOF);
        assertTokenTypesIgnoreCase("call pe?", OPCODE_Z80_CALL, COND_WS, ID_IDENTIFIER, EOF);
        assertTokenTypesIgnoreCase("call pe>", OPCODE_Z80_CALL, COND_WS, COND_PE, OP_GT, EOF);
        assertTokenTypesIgnoreCase("call pe#", OPCODE_Z80_CALL, COND_WS, COND_PE, COMMENT, EOF);
        assertTokenTypesIgnoreCase("call pe\"", OPCODE_Z80_CALL, COND_WS, COND_PE, ERROR, EOF);
        assertTokenTypesIgnoreCase("call pe'", OPCODE_Z80_CALL, COND_WS, COND_PE, ERROR, EOF);
        assertTokenTypesIgnoreCase("call pe(", OPCODE_Z80_CALL, COND_WS, COND_PE, SEP_LPAR, EOF);
        assertTokenTypesIgnoreCase("call pe)", OPCODE_Z80_CALL, COND_WS, COND_PE, SEP_RPAR, EOF);
        assertTokenTypesIgnoreCase("call pe,", OPCODE_Z80_CALL, COND_WS, COND_PE, SEP_COMMA, EOF);
        assertTokenTypesIgnoreCase("call pe.", OPCODE_Z80_CALL, COND_WS, ID_IDENTIFIER, EOF);
        assertTokenTypesIgnoreCase("call pe=", OPCODE_Z80_CALL, COND_WS, COND_PE, OP_EQUAL, EOF);
        assertTokenTypesIgnoreCase("call pe<", OPCODE_Z80_CALL, COND_WS, COND_PE, OP_LT, EOF);
        assertTokenTypesIgnoreCase("call pe&", OPCODE_Z80_CALL, COND_WS, COND_PE, OP_AND_2, EOF);
        assertTokenTypesIgnoreCase("call pe+", OPCODE_Z80_CALL, COND_WS, COND_PE, OP_ADD, EOF);
        assertTokenTypesIgnoreCase("call pe-", OPCODE_Z80_CALL, COND_WS, COND_PE, OP_SUBTRACT, EOF);
        assertTokenTypesIgnoreCase("call pe/", OPCODE_Z80_CALL, COND_WS, COND_PE, OP_DIVIDE, EOF);
        assertTokenTypesIgnoreCase("call pe;", OPCODE_Z80_CALL, COND_WS, COND_PE, COMMENT, EOF);
        assertTokenTypesIgnoreCase("call pe/**/", OPCODE_Z80_CALL, COND_WS, COND_PE, COMMENT2, EOF);
        assertTokenTypesIgnoreCase("call pe", OPCODE_Z80_CALL, COND_WS, COND_PE, EOF);
        assertTokenTypesIgnoreCase("call pe\n", OPCODE_Z80_CALL, COND_WS, COND_PE, EOL, EOF);
        assertTokenTypesIgnoreCase("call pe\f", OPCODE_Z80_CALL, COND_WS, COND_PE, WS, EOF);
        assertTokenTypesIgnoreCase("call pe\r", OPCODE_Z80_CALL, COND_WS, COND_PE, EOF);
        assertTokenTypesIgnoreCase("call pe0", OPCODE_Z80_CALL, COND_WS, ID_IDENTIFIER, EOF);
    }

    @Test
    public void testParsePreprocessor() {
        assertTokenTypesIgnoreCase("ORG", PREP_ORG, EOF);
        assertTokenTypesIgnoreCase("EQU", PREP_EQU, EOF);
        assertTokenTypesIgnoreCase("VAR", PREP_VAR, EOF);
        assertTokenTypesIgnoreCase("INCLUDE", PREP_INCLUDE, EOF);
        assertTokenTypesIgnoreCase("IF", PREP_IF, EOF);
        assertTokenTypesIgnoreCase("ELSE", PREP_ELSE, EOF);
        assertTokenTypesIgnoreCase("ENDIF", PREP_ENDIF, EOF);
        assertTokenTypesIgnoreCase("MACRO", PREP_MACRO, EOF);
        assertTokenTypesIgnoreCase("ENDM", PREP_ENDM, EOF);
        assertTokenTypesIgnoreCase("DB", PREP_DB, EOF);
        assertTokenTypesIgnoreCase("DW", PREP_DW, EOF);
        assertTokenTypesIgnoreCase("DS", PREP_DS, EOF);
        assertTokenTypesIgnoreCase("$", PREP_ADDR, EOF);
    }

    @Test
    public void testRegisters() {
        assertTokenTypesIgnoreCase("A", REG_A, EOF);
        assertTokenTypesIgnoreCase("B", REG_B, EOF);
        assertTokenTypesIgnoreCase("C", REG_C, EOF);
        assertTokenTypesIgnoreCase("D", REG_D, EOF);
        assertTokenTypesIgnoreCase("E", REG_E, EOF);
        assertTokenTypesIgnoreCase("H", REG_H, EOF);
        assertTokenTypesIgnoreCase("L", REG_L, EOF);
        assertTokenTypesIgnoreCase("AF", REG_AF, EOF);
        assertTokenTypesIgnoreCase("AF'", REG_AFF, EOF);
        assertTokenTypesIgnoreCase("SP", REG_SP, EOF);
        assertTokenTypesIgnoreCase("IX", REG_IX, EOF);
        assertTokenTypesIgnoreCase("IY", REG_IY, EOF);
        assertTokenTypesIgnoreCase("IXH", REG_IXH, EOF);
        assertTokenTypesIgnoreCase("IXL", REG_IXL, EOF);
        assertTokenTypesIgnoreCase("IYH", REG_IYH, EOF);
        assertTokenTypesIgnoreCase("IYL", REG_IYL, EOF);
        assertTokenTypesIgnoreCase("R", REG_R, EOF);
        assertTokenTypesIgnoreCase("I", REG_I, EOF);
    }

    @Test
    public void testOperators1() {
        assertTokenTypes("+-*/=<<>><><=>=^%|&",
                OP_ADD, OP_SUBTRACT, OP_MULTIPLY, OP_DIVIDE, OP_EQUAL, OP_SHL_2, OP_SHR_2, OP_LT, OP_GT, OP_LTE, OP_GTE,
                OP_XOR_2, OP_MOD_2, OP_OR_2, OP_AND_2, EOF);
    }

    @Test
    public void testOperators2() {
        assertTokenTypesIgnoreCase("MOD", OP_MOD, EOF);
        assertTokenTypesIgnoreCase("SHR", OP_SHR, EOF);
        assertTokenTypesIgnoreCase("SHL", OP_SHL, EOF);
        assertTokenTypesIgnoreCase("NOT", OP_NOT, EOF);
    }

    @Test
    public void testCombineSpaceWithNoSpaceTokens() {
        assertTokenTypes("abc=(^,MOD)", ID_IDENTIFIER, OP_EQUAL, SEP_LPAR, OP_XOR_2, SEP_COMMA, OP_MOD, SEP_RPAR, EOF);
    }
}
