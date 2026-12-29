/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.emulib.plugin.compiler.antlr.AntlrLexer;

import java.util.HashMap;
import java.util.Map;

import static net.emustudio.plugins.compiler.as8086.As8086Lexer.*;

/**
 * Lexical analyzer for the source code editor.
 * <p>
 * The grammar recognizes a label only in the parser, because a colon also separates the segment and the offset of a far
 * address. This analyzer recognizes it by its place at the beginning of a line.
 */
final class EditorLexer implements LexicalAnalyzer {
    private static final Map<Integer, TokenType> TYPES = new HashMap<>();

    static {
        map(TokenType.PREPROCESSOR, ORG, EQU, DB, DW, DD, DUP, END, CPU_8086, MODEL, TINY, CODE, DATA, MASM, LOCAL,
                INCLUDE, EVEN, ERRNZ, MACRO, ENDM);
        map(TokenType.RESERVED, PREFIX, MNEMONIC, BYTE, WORD, DWORD, PTR, SHORT, NEAR, FAR,
                AND, OR, XOR, NOT, SHL, SHR);
        map(TokenType.REGISTER, REG8, REG16, SEGREG);
        map(TokenType.OPERATOR, PLUS, MINUS, STAR, SLASH, MOD, OFFSET, HIGH, LOW, DOLLAR);
        map(TokenType.SEPARATOR, COLON, COMMA, LBRACK, RBRACK, LPAREN, RPAREN, LT, GT);
        map(TokenType.IDENTIFIER, ID);
        map(TokenType.LITERAL, NUMBER, STRING, QUESTION);
        map(TokenType.INCLUDE_PATH, INCLUDE_FILENAME);
        map(TokenType.COMMENT, COMMENT);
        map(TokenType.WHITESPACE, WS, EOL);
        map(TokenType.ERROR, ERROR);
    }

    private final AntlrLexer lexer = new AntlrLexer(new As8086Lexer(null), TYPES);
    private char[] text = new char[0];
    private int offset;
    private int length;
    private boolean labelAllowed;

    private static void map(TokenType type, int... antlrTypes) {
        for (int antlrType : antlrTypes) {
            TYPES.put(antlrType, type);
        }
    }

    @Override
    public void reset(char[] text, int offset, int length) {
        this.text = text;
        this.offset = offset;
        this.length = length;
        labelAllowed = true;
        lexer.reset(text, offset, length);
    }

    @Override
    public Token next() {
        Token token = lexer.next();
        switch (token.getType()) {
            case WHITESPACE:
                labelAllowed |= token.getText().endsWith("\n") || token.getText().endsWith("\r");
                return token;
            case SEPARATOR: // a colon after a label; another label can follow
                labelAllowed &= token.getText().equals(":");
                return token;
            case IDENTIFIER:
                if (labelAllowed && isColonAt(token.getOffset() + token.getText().length())) {
                    return new Token(TokenType.LABEL, token.getOffset(), token.getText());
                }
                break;
            default:
                break;
        }
        labelAllowed = false;
        return token;
    }

    private boolean isColonAt(int position) {
        while (position < length && (text[offset + position] == ' ' || text[offset + position] == '\t')) {
            position++;
        }
        return position < length && text[offset + position] == ':';
    }
}
