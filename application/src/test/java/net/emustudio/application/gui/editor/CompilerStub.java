/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;

import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Compilers with a trivial language.
 */
final class CompilerStub {

    private CompilerStub() {
    }

    /**
     * @return compiler which returns those tokens which are in the analyzed line at their offset
     */
    static Compiler create(List<Token> tokens) {
        return create((String line) -> tokens.stream()
                .filter(token -> line.startsWith(token.getText(), token.getOffset()))
                .collect(Collectors.toList()));
    }

    /**
     * @return compiler of a language which has only comments from the delimiter to the end of the line, and identifiers
     */
    static Compiler withComments(String delimiter) {
        return create((String line) -> List.of(
                new Token(line.startsWith(delimiter) ? TokenType.COMMENT : TokenType.IDENTIFIER, 0, line)));
    }

    static Compiler create(Function<String, List<Token>> tokenize) {
        return create(new LexicalAnalyzer() {
            private Iterator<Token> tokens;

            @Override
            public void reset(char[] text, int offset, int length) {
                tokens = tokenize.apply(new String(text, offset, length)).iterator();
            }

            @Override
            public Token next() {
                return tokens.hasNext() ? tokens.next() : new Token(TokenType.EOF, 0, "");
            }
        });
    }

    static Compiler create(LexicalAnalyzer lexer) {
        Compiler compiler = mock(Compiler.class);
        when(compiler.createLexer()).thenReturn(lexer);
        when(compiler.getSourceFileTypes()).thenReturn(List.of());
        return compiler;
    }
}
