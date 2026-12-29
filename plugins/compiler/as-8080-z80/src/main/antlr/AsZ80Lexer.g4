/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
// The numbers of tokens follow the 8080 lexer, because both dialects have a common parser. Instructions with the same name
// have different tokens, because their operands differ.
lexer grammar AsZ80Lexer;

import AsmLexerRules;

options {
    tokenVocab = As8080Lexer;
    caseInsensitive = true;
}

OPCODE_Z80_ADC: 'adc';
OPCODE_Z80_ADD: 'add';
OPCODE_Z80_AND: 'and';
OPCODE_Z80_BIT: 'bit';
OPCODE_Z80_CALL: 'call' -> pushMode(CONDITION);
OPCODE_Z80_CCF: 'ccf';
OPCODE_Z80_CP: 'cp';
OPCODE_Z80_CPD: 'cpd';
OPCODE_Z80_CPDR: 'cpdr';
OPCODE_Z80_CPI: 'cpi';
OPCODE_Z80_CPIR: 'cpir';
OPCODE_Z80_CPL: 'cpl';
OPCODE_Z80_DAA: 'daa';
OPCODE_Z80_DEC: 'dec';
OPCODE_Z80_DI: 'di';
OPCODE_Z80_DJNZ: 'djnz';
OPCODE_Z80_EI: 'ei';
OPCODE_Z80_EX: 'ex';
OPCODE_Z80_EXX: 'exx';
OPCODE_Z80_HALT: 'halt';
OPCODE_Z80_IM: 'im' -> pushMode(IM_NUMBER);
OPCODE_Z80_IN: 'in';
OPCODE_Z80_INC: 'inc';
OPCODE_Z80_IND: 'ind';
OPCODE_Z80_INDR: 'indr';
OPCODE_Z80_INI: 'ini';
OPCODE_Z80_INIR: 'inir';
OPCODE_Z80_JP: 'jp' -> pushMode(CONDITION);
OPCODE_Z80_JR: 'jr' -> pushMode(CONDITION);
OPCODE_Z80_LD: 'ld';
OPCODE_Z80_LDD: 'ldd';
OPCODE_Z80_LDDR: 'lddr';
OPCODE_Z80_LDI: 'ldi';
OPCODE_Z80_LDIR: 'ldir';
OPCODE_Z80_NEG: 'neg';
OPCODE_Z80_NOP: 'nop';
OPCODE_Z80_OR: 'or';
OPCODE_Z80_OTDR: 'otdr';
OPCODE_Z80_OTIR: 'otir';
OPCODE_Z80_OUT: 'out';
OPCODE_Z80_OUTD: 'outd';
OPCODE_Z80_OUTI: 'outi';
OPCODE_Z80_POP: 'pop';
OPCODE_Z80_PUSH: 'push';
OPCODE_Z80_RES: 'res';
OPCODE_Z80_RET: 'ret' -> pushMode(CONDITION);
OPCODE_Z80_RETI: 'reti';
OPCODE_Z80_RETN: 'retn';
OPCODE_Z80_RL: 'rl';
OPCODE_Z80_RLA: 'rla';
OPCODE_Z80_RLC: 'rlc';
OPCODE_Z80_RLCA: 'rlca';
OPCODE_Z80_RLD: 'rld';
OPCODE_Z80_RR: 'rr';
OPCODE_Z80_RRA: 'rra';
OPCODE_Z80_RRC: 'rrc';
OPCODE_Z80_RRCA: 'rrca';
OPCODE_Z80_RRD: 'rrd';
OPCODE_Z80_RST: 'rst';
OPCODE_Z80_SBC: 'sbc';
OPCODE_Z80_SCF: 'scf';
OPCODE_Z80_SET: 'set';
OPCODE_Z80_SLA: 'sla';
OPCODE_Z80_SRA: 'sra';
OPCODE_Z80_SLL: 'sll';
OPCODE_Z80_SRL: 'srl';
OPCODE_Z80_SUB: 'sub';
OPCODE_Z80_XOR: 'xor';

REG_IX: 'ix';
REG_IXH: 'ixh';
REG_IXL: 'ixl';
REG_IY: 'iy';
REG_IYH: 'iyh';
REG_IYL: 'iyl';
REG_BC: 'bc';
REG_DE: 'de';
REG_HL: 'hl';
REG_AF: 'af';
REG_AFF: 'af' '\'';
REG_I: 'i';
REG_R: 'r';

mode CONDITION;
COND_C:  'c'    ({_input.LA(1) == -1 || (!Character.isLetterOrDigit((char)_input.LA(1)) && "_?@.".indexOf((char)_input.LA(1)) == -1)}?) -> popMode;
COND_NC: 'nc'   ({_input.LA(1) == -1 || (!Character.isLetterOrDigit((char)_input.LA(1)) && "_?@.".indexOf((char)_input.LA(1)) == -1)}?) -> popMode;
COND_Z:  'z'    ({_input.LA(1) == -1 || (!Character.isLetterOrDigit((char)_input.LA(1)) && "_?@.".indexOf((char)_input.LA(1)) == -1)}?) -> popMode;
COND_NZ: 'nz'   ({_input.LA(1) == -1 || (!Character.isLetterOrDigit((char)_input.LA(1)) && "_?@.".indexOf((char)_input.LA(1)) == -1)}?) -> popMode;
COND_M:  'm'    ({_input.LA(1) == -1 || (!Character.isLetterOrDigit((char)_input.LA(1)) && "_?@.".indexOf((char)_input.LA(1)) == -1)}?) -> popMode;
COND_PE: 'pe'   ({_input.LA(1) == -1 || (!Character.isLetterOrDigit((char)_input.LA(1)) && "_?@.".indexOf((char)_input.LA(1)) == -1)}?) -> popMode;
COND_PO: 'po'   ({_input.LA(1) == -1 || (!Character.isLetterOrDigit((char)_input.LA(1)) && "_?@.".indexOf((char)_input.LA(1)) == -1)}?) -> popMode;
COND_P:  'p'    ({_input.LA(1) == -1 || (!Character.isLetterOrDigit((char)_input.LA(1)) && "_?@.".indexOf((char)_input.LA(1)) == -1)}?) -> popMode;
COND_WS: [ \t\f]+ -> channel(HIDDEN);
ERROR_COND: () -> popMode,skip;

mode IM_NUMBER;
IM_01: '0/1' -> popMode;
IM_0: '0' -> popMode;
IM_1: '1' -> popMode;
IM_2: '2' -> popMode;
IM_WS: [ \t\f]+ -> channel(HIDDEN);
ERROR_IM: ({"012".indexOf((char) _input.LA(1)) == -1}?) -> popMode,skip;
