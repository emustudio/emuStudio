/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.misc.IntervalSet;

import java.util.Locale;

/**
 * Parser with syntax errors which mention only tokens of its dialect, as they are written in source code.
 */
final class DialectParser extends AsmParser {
    private static final String Z80_OPCODE_PREFIX = "OPCODE_Z80_";
    private static final Vocabulary TOKEN_NAMES = createTokenNames();

    DialectParser(Dialect dialect, TokenStream input) {
        super(input);
        setErrorHandler(new ErrorStrategy(tokensOf(dialect.createLexer(null))));
    }

    @Override
    public Vocabulary getVocabulary() {
        return TOKEN_NAMES;
    }

    private static IntervalSet tokensOf(Lexer lexer) {
        IntervalSet tokens = new IntervalSet(Token.EOF);
        for (String rule : lexer.getRuleNames()) {
            tokens.add(lexer.getTokenType(rule)); // INVALID_TYPE of fragments is never expected
        }
        return tokens;
    }

    // ANTLR forgets literals which both lexers define
    private static Vocabulary createTokenNames() {
        Vocabulary vocabulary = AsmParser.VOCABULARY;
        String[] literals = new String[vocabulary.getMaxTokenType() + 1];
        String[] symbols = new String[literals.length];
        for (int type = 1; type < literals.length; type++) {
            symbols[type] = vocabulary.getSymbolicName(type);
            literals[type] = As8080Lexer.VOCABULARY.getLiteralName(type);
            if (literals[type] == null) {
                literals[type] = vocabulary.getLiteralName(type);
            }
            if (literals[type] == null && symbols[type] != null && symbols[type].startsWith(Z80_OPCODE_PREFIX)) {
                literals[type] = "'" + symbols[type].substring(Z80_OPCODE_PREFIX.length()).toLowerCase(Locale.ENGLISH) + "'";
            }
        }
        return new VocabularyImpl(literals, symbols);
    }

    private static final class ErrorStrategy extends DefaultErrorStrategy {
        private final IntervalSet dialectTokens;

        private ErrorStrategy(IntervalSet dialectTokens) {
            this.dialectTokens = dialectTokens;
        }

        @Override
        protected IntervalSet getExpectedTokens(Parser recognizer) {
            return super.getExpectedTokens(recognizer).and(dialectTokens);
        }

        @Override
        protected void reportInputMismatch(Parser recognizer, InputMismatchException e) {
            String expected = e.getExpectedTokens().and(dialectTokens).toString(recognizer.getVocabulary());
            recognizer.notifyErrorListeners(e.getOffendingToken(),
                    "mismatched input " + getTokenErrorDisplay(e.getOffendingToken()) + " expecting " + expected, e);
        }
    }
}
