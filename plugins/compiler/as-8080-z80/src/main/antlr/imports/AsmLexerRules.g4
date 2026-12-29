/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
// Tokens of both dialects. Keywords of a dialect go before them.
lexer grammar AsmLexerRules;

COMMENT: ('//' | '--' | ';' | '#' ) ~[\r\n]*;
COMMENT2: '/*' .*? '*/';

// preprocessor
PREP_ORG: 'org';
PREP_DISP: 'disp';
PREP_ENT: 'ent';
PREP_EQU: 'equ';
PREP_VAR: 'var' | '.'? 'defl';
PREP_IF: 'if';
PREP_ELSE: 'else';
PREP_ENDIF: 'endif';
PREP_INCLUDE: 'include' -> pushMode(INCLUDE);
PREP_MACRO: 'macro';
PREP_ENDM: 'endm';
PREP_DB: 'db';
PREP_DW: 'dw';
PREP_DS: '.'? ('ds' | 'defs' | 'block');
PREP_SAVE: '.'? 'save';
PREP_ASSERT: '.'? 'assert';
PREP_ALIGN: '.'? 'align';
PREP_INCBIN: '.'? ('incbin' | 'binary' | 'insert') -> pushMode(BINARY_PATH);
PREP_REPEAT: '.'? ('dup' | 'rept');
PREP_ENDREP: '.'? ('edup' | 'endr');
PREP_ADDR: '$';
PREP_END: 'end';

// registers
REG_A: 'a';
REG_B: 'b';
REG_C: 'c';
REG_D: 'd';
REG_E: 'e';
REG_H: 'h';
REG_L: 'l';
REG_SP: 'sp';

// operators
OP_MOD: 'mod';
OP_SHR: 'shr';
OP_SHL: 'shl';
OP_NOT: 'not';

// literals
LIT_HEXNUMBER_1: '0x' [0-9a-f]+;
LIT_NUMBER: [0-9]+ 'd'?;
LIT_HEXNUMBER_2: [0-9a-f]+ 'h';
LIT_OCTNUMBER: [0-7]+ [oq];
LIT_BINNUMBER: [01]+ 'b';
LIT_DS_STRING_1: SINGLE_STRING [zc];
LIT_DS_STRING_2: DOUBLE_STRING [zc];
LIT_STRING_1: SINGLE_STRING;
LIT_STRING_2: DOUBLE_STRING;
fragment SINGLE_STRING: '\'' ('\'\'' | ~['])* '\'';
fragment DOUBLE_STRING: '"' ('\\' . | ~["\\])* '"';

// other
OP_CONCAT: '..';
ID_IDENTIFIER: [a-z_?@.] [a-z_?@.0-9]*;
ID_LABEL: ID_IDENTIFIER ':';

ERROR : ~([+:.* \t\f\r\n(),=/-]|'~'|'>'|'<'|'&'|'|'|'%'|'^')+ | ':' | '.';

// separators - not requiring space inbetween
SEP_LPAR: '(';
SEP_RPAR: ')';
SEP_COMMA: ',';

// operators not requiring space inbetween
OP_ADD: '+';
OP_SUBTRACT: '-';
OP_MULTIPLY: '*';
OP_DIVIDE: '/';
OP_EQUAL: '=';
OP_EQUAL_2: '==';
OP_NOT_EQUAL: '!=';
OP_GT: '>';
OP_GTE: '>=';
OP_LT: '<';
OP_LTE: '<=';
OP_MOD_2: '%';
OP_SHR_2: '>>';
OP_SHL_2: '<<';
OP_NOT_2: '~';
OP_AND_2: '&';
OP_OR_2: '|';
OP_XOR_2: '^';

WS : [ \t\f]+ -> channel(HIDDEN);
EOL: '\r'? '\n';

mode BINARY_PATH;
BINARY_WS: [ \t\f]+ -> channel(HIDDEN);
BINARY_QUOTED: ('"' ~["\r\n]* '"' | '\'' ~['\r\n]* '\'') -> mode(BINARY_TAIL);
BINARY_ANGLE: '<' ~[>\r\n]* '>' -> mode(BINARY_TAIL);
BINARY_BARE: ~[ \t\f\r\n"'<;,]+ -> mode(BINARY_TAIL);
BINARY_EOL: '\r'? '\n' -> type(EOL), popMode;
BINARY_INVALID: . -> type(ERROR), popMode;

mode BINARY_TAIL;
BINARY_TAIL_WS: [ \t\f]+ -> type(BINARY_WS), channel(HIDDEN);
BINARY_CONCAT: '..' -> type(OP_CONCAT), mode(BINARY_PATH);
BINARY_SLICE: ',' -> type(SEP_COMMA), popMode;
BINARY_TAIL_COMMENT: ('//' | '--' | ';' | '#') ~[\r\n]* -> type(COMMENT), popMode;
BINARY_TAIL_EOL: '\r'? '\n' -> type(EOL), popMode;
BINARY_TAIL_INVALID: . -> type(ERROR), popMode;

// The path has its own token, so that the editor can find included files
mode INCLUDE;
INCLUDE_WS: [ \t\f]+ -> type(WS), channel(HIDDEN);
INCLUDE_PATH: ('\'' ~['\r\n]* '\'' | '"' ~["\r\n]* '"') -> popMode;
INCLUDE_EOL: '\r'? '\n' -> type(EOL), popMode;
INCLUDE_ERROR: . -> type(ERROR), popMode;
