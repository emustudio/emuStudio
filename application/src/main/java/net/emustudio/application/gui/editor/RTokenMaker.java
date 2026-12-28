/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.jcip.annotations.NotThreadSafe;
import org.fife.ui.rsyntaxtextarea.AbstractTokenMaker;
import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rsyntaxtextarea.TokenMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.text.Segment;

/**
 * Highlights a line with the lexical analyzer of the compiler. Text which no token covers is marked as an error.
 */
@NotThreadSafe
public class RTokenMaker extends AbstractTokenMaker {
    /**
     * Token type of {@link TokenType#INCLUDE_PATH}; no other token type has it.
     */
    public static final int INCLUDE_PATH = Token.LITERAL_STRING_DOUBLE_QUOTE;

    private final static Logger LOGGER = LoggerFactory.getLogger(RTokenMaker.class);
    private final LexicalAnalyzer lexer;

    public RTokenMaker(Compiler compiler) {
        this.lexer = compiler.createLexer();
    }

    private static int getTokenMakerType(TokenType type) {
        switch (type) {
            case RESERVED:
                return Token.RESERVED_WORD;
            case PREPROCESSOR:
                return Token.PREPROCESSOR;
            case REGISTER:
                return Token.RESERVED_WORD_2;
            case SEPARATOR:
                return Token.SEPARATOR;
            case OPERATOR:
                return Token.OPERATOR;
            case COMMENT:
                return Token.COMMENT_EOL;
            case LITERAL:
                return Token.LITERAL_NUMBER_DECIMAL_INT;
            case IDENTIFIER:
                return Token.IDENTIFIER;
            case LABEL:
                return Token.ANNOTATION;
            case INCLUDE_PATH:
                return INCLUDE_PATH;
            case ERROR:
                return Token.ERROR_IDENTIFIER;
            default:
                return Token.WHITESPACE;
        }
    }

    @Override
    public Token getTokenList(Segment text, int initialTokenType, int startOffset) {
        resetTokenList();
        int position = 0;
        try {
            lexer.reset(text.array, text.offset, text.count);
            for (var token = lexer.next(); token.getType() != TokenType.EOF; token = lexer.next()) {
                int tokenStart = token.getOffset();
                int tokenEnd = Math.min(tokenStart + token.getText().length(), text.count);
                if (tokenStart < position || tokenEnd <= tokenStart) {
                    break; // the lexer went back or does not advance
                }
                addErrorUpTo(text, position, tokenStart, startOffset);
                addToken(text, text.offset + tokenStart, text.offset + tokenEnd - 1,
                        getTokenMakerType(token.getType()), startOffset + tokenStart);
                position = tokenEnd;
            }
        } catch (RuntimeException e) {
            LOGGER.error("Lexical analyzer failed", e);
        }
        addErrorUpTo(text, position, text.count, startOffset);
        addNullToken();
        return firstToken;
    }

    private void addErrorUpTo(Segment text, int from, int to, int startOffset) {
        if (from < to) {
            addToken(text, text.offset + from, text.offset + to - 1, Token.ERROR_CHAR, startOffset + from);
        }
    }

    @Override
    public TokenMap getWordsToHighlight() {
        return new TokenMap();
    }
}
