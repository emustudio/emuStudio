/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
grammar As8086;

options { caseInsensitive = true; }

@lexer::members {
    private boolean expectingIncludeFilename;

    @Override
    public Token emit() {
        Token token = super.emit();
        if (token.getChannel() == Token.DEFAULT_CHANNEL) {
            expectingIncludeFilename = token.getType() == INCLUDE;
        }
        return token;
    }

    @Override
    public void reset() {
        super.reset();
        expectingIncludeFilename = false;
    }
}

program: topLevel? (EOL topLevel?)* EOF;
topLevel: macroDefinition | line;
line: label+ (statement | macroCall | includeDirective)? | statement | macroCall | includeDirective;
label: ID COLON;
includeDirective
    : INCLUDE (filename=INCLUDE_FILENAME | {notifyErrorListeners($start, "Expected include filename", null);})
    ;

macroDefinition: ID MACRO macroNames? EOL (macroLocal? EOL)* (macroBodyLine? EOL)* ENDM;
macroLocal: LOCAL macroNames;
macroNames: ID (COMMA ID)*;
macroBodyLine: ~(EOL | MACRO | ENDM | LOCAL)+;

macroCall: ID (macroArgument (COMMA macroArgument)*)?;
macroArgument: macroText | macroToken+;
macroText: LT (macroToken | macroText | COMMA)* GT;
macroToken
    : LPAREN (macroToken | macroText | COMMA)* RPAREN
    | LBRACK (macroToken | macroText | COMMA)* RBRACK
    | ~(EOL | COMMA | LPAREN | RPAREN | LBRACK | RBRACK | LT | GT | MACRO | ENDM | LOCAL | ERROR)
    ;
expandedLine: line EOF;

statement
    : ORG expression
    | ID EQU expression
    | ID? dataWidth initializer (COMMA initializer)*
    | END expression?
    | EVEN
    | ERRNZ expression
    | MODEL TINY
    | CODE | DATA | CPU_8086 | MASM
    | instruction
    ;

dataWidth: DB | DW | DD;
initializer: expression DUP LPAREN initializer (COMMA initializer)* RPAREN | QUESTION | expression;
instruction: prefix* mnemonic (operand (COMMA operand)*)?;
prefix: PREFIX | SEGREG COLON;
mnemonic: MNEMONIC | AND | OR | XOR | NOT | SHL | SHR;

operand: ((size PTR)? (distance PTR?)? | distance size PTR) (SEGREG COLON)? (register | memory | expression (COLON expression)?);
size: BYTE | WORD | DWORD;
distance: SHORT | NEAR | FAR;
register: REG8 | REG16 | SEGREG;
memory: expression? LBRACK address RBRACK;
address: (PLUS | MINUS)? addressTerm ((PLUS | MINUS) addressTerm)*;
addressTerm: register | product;

expression: bitOr;
bitOr: bitAnd ((OR | XOR) bitAnd)*;
bitAnd: bitNot (AND bitNot)*;
bitNot: NOT bitNot | sum;
sum: product ((PLUS | MINUS) product)*;
product: unary ((STAR | SLASH | MOD | SHL | SHR) unary)*;
unary: (PLUS | MINUS | OFFSET | HIGH | LOW) unary | atom;
atom: NUMBER | STRING | ID | DOLLAR | LPAREN expression RPAREN;

INCLUDE_FILENAME: {expectingIncludeFilename}? (QUOTED | ~[ \t\f\r\n;"']+);
INCLUDE: 'include';
ORG: 'org';
EQU: 'equ';
DB: 'db';
DW: 'dw';
DD: 'dd';
DUP: 'dup';
END: 'end';
EVEN: 'even';
ERRNZ: '.errnz';
CPU_8086: '.8086';
MODEL: '.model';
TINY: 'tiny';
CODE: '.code';
DATA: '.data';
MASM: 'masm';
MACRO: 'macro';
ENDM: 'endm';
LOCAL: 'local';
BYTE: 'byte';
WORD: 'word';
DWORD: 'dword';
PTR: 'ptr';
SHORT: 'short';
NEAR: 'near';
FAR: 'far';
OFFSET: 'offset';
HIGH: 'high';
LOW: 'low';
MOD: 'mod';
AND: 'and';
OR: 'or';
XOR: 'xor';
NOT: 'not';
SHL: 'shl';
SHR: 'shr';

REG8: 'al' | 'cl' | 'dl' | 'bl' | 'ah' | 'ch' | 'dh' | 'bh';
REG16: 'ax' | 'cx' | 'dx' | 'bx' | 'sp' | 'bp' | 'si' | 'di';
SEGREG: 'es' | 'cs' | 'ss' | 'ds';
PREFIX: 'lock' | 'rep' | 'repe' | 'repz' | 'repne' | 'repnz';
MNEMONIC
    : 'aaa' | 'aad' | 'aam' | 'aas' | 'adc' | 'add' | 'call' | 'cbw' | 'clc'
    | 'cld' | 'cli' | 'cmc' | 'cmp' | 'cmpsb' | 'cmpsw' | 'cwd' | 'daa' | 'das'
    | 'dec' | 'div' | 'esc' | 'hlt' | 'idiv' | 'imul' | 'in' | 'inc' | 'int'
    | 'int3' | 'into' | 'iret' | 'ja' | 'jae' | 'jb' | 'jbe' | 'jc' | 'jcxz'
    | 'je' | 'jg' | 'jge' | 'jl' | 'jle' | 'jmp' | 'jna' | 'jnae' | 'jnb'
    | 'jnbe' | 'jnc' | 'jne' | 'jng' | 'jnge' | 'jnl' | 'jnle' | 'jno' | 'jnp'
    | 'jns' | 'jnz' | 'jo' | 'jp' | 'jpe' | 'jpo' | 'js' | 'jz' | 'lahf'
    | 'lds' | 'lea' | 'les' | 'lodsb' | 'lodsw' | 'loop' | 'loope' | 'loopne'
    | 'loopnz' | 'loopz' | 'mov' | 'movsb' | 'movsw' | 'mul' | 'neg' | 'nop'
    | 'out' | 'pop' | 'popf' | 'push' | 'pushf' | 'rcl' | 'rcr' | 'ret' | 'retf'
    | 'retn' | 'rol' | 'ror' | 'sahf' | 'sal' | 'salc' | 'sar' | 'sbb' | 'scasb' | 'scasw'
    | 'setmo' | 'setmoc' | 'stc' | 'std' | 'sti' | 'stosb' | 'stosw' | 'sub' | 'test' | 'wait'
    | 'xchg' | 'xlat' | 'xlatb'
    ;

NUMBER: [0-9][0-9a-f]* 'h' | [01]+ 'b' | [0-7]+ [oq] | [0-9]+ 'd'?;
STRING: QUOTED;
fragment QUOTED: '\'' (~['\r\n] | '\'\'')* '\'' | '"' (~["\r\n] | '""')* '"';
QUESTION: '?';
ID: [a-z_@?] [a-z_@?0-9$]*;
DOLLAR: '$';
COLON: ':';
COMMA: ',';
LBRACK: '[';
RBRACK: ']';
LPAREN: '(';
RPAREN: ')';
LT: '<';
GT: '>';
PLUS: '+';
MINUS: '-';
STAR: '*';
SLASH: '/';
COMMENT: ';' ~[\r\n]* -> channel(HIDDEN);
WS: [ \t\f]+ -> channel(HIDDEN);
EOL: '\r\n' | [\r\n];
ERROR: .;
