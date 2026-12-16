/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.antlr.AntlrLexicalAnalyzer;

import java.util.List;

import static net.emustudio.plugins.compiler.as8086.As8086Lexer.*;

/**
 * Adapts ANTLR tokens to the editor's highlighting and whole-source navigation contracts.
 */
final class LexicalAnalyzerImpl extends AntlrLexicalAnalyzer {
    private static final int[] TYPES = new int[ERROR + 1];

    static {
        map(Token.PREPROCESSOR, ORG, EQU, DB, DW, DD, DUP, END, CPU_8086, MODEL, TINY, CODE, DATA, MASM, LOCAL,
                INCLUDE, EVEN, ERRNZ);
        map(Token.BLOCK_START, MACRO);
        map(Token.BLOCK_END, ENDM);
        map(Token.RESERVED, PREFIX, MNEMONIC, BYTE, WORD, DWORD, PTR, SHORT, NEAR, FAR,
                AND, OR, XOR, NOT, SHL, SHR);
        map(Token.REGISTER, REG8, REG16, SEGREG);
        map(Token.OPERATOR, PLUS, MINUS, STAR, SLASH, MOD, OFFSET, HIGH, LOW, DOLLAR);
        map(Token.SEPARATOR, COLON, COMMA, LBRACK, RBRACK, LPAREN, RPAREN, LT, GT);
        map(Token.IDENTIFIER, ID);
        map(Token.LITERAL, NUMBER, STRING, QUESTION, INCLUDE_FILENAME);
        map(Token.COMMENT, COMMENT);
        map(Token.WHITESPACE, WS, EOL);
        map(Token.ERROR, ERROR);
    }

    LexicalAnalyzerImpl(As8086Lexer lexer) {
        super(lexer, TYPES, ";");
    }

    private static void map(int editorType, int... antlrTypes) {
        for (int type : antlrTypes) TYPES[type] = editorType;
    }

    @Override
    public List<Token> analyze(String source) {
        return SourceAnalysis.analyze(source, TYPES);
    }
}
