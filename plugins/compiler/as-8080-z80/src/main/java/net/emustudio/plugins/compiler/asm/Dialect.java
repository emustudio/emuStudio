/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.Lexer;

import java.util.function.Function;

/**
 * Instruction set of source code. Only the lexer differs; the parser accepts instructions of both dialects.
 */
public enum Dialect {
    I8080(As8080Lexer::new),
    Z80(AsZ80Lexer::new);

    private final Function<CharStream, Lexer> lexer;

    Dialect(Function<CharStream, Lexer> lexer) {
        this.lexer = lexer;
    }

    /**
     * Creates a lexer.
     *
     * @param input source code; null if the lexer gets it later
     * @return new lexer
     */
    public Lexer createLexer(CharStream input) {
        return lexer.apply(input);
    }
}
