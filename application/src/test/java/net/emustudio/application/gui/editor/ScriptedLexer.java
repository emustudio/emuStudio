/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.Token;

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Emits each scripted token whose text occurs at its offset in the lexed line, so one script serves
 * every line of a document. A null token is always emitted, to simulate a misbehaving lexer.
 */
final class ScriptedLexer implements LexicalAnalyzer {
    private final List<Token> script;
    private String lineCommentStart;
    private Iterator<Token> line = List.<Token>of().iterator();
    String lastInput;

    ScriptedLexer(Token... script) {
        this.script = Arrays.asList(script);
    }

    ScriptedLexer withLineComment(String start) {
        this.lineCommentStart = start;
        return this;
    }

    @Override
    public Token next() {
        return line.next();
    }

    @Override
    public boolean hasNext() {
        return line.hasNext();
    }

    @Override
    public void reset(char[] array, int offset, int length) {
        lastInput = new String(array, offset, length);
        line = script.stream()
                .filter(token -> token == null || occursIn(lastInput, token))
                .collect(Collectors.toList())
                .iterator();
    }

    @Override
    public String[] getLineCommentStartAndEnd() {
        return lineCommentStart == null ? null : new String[]{lineCommentStart, null};
    }

    private static boolean occursIn(String text, Token token) {
        return token.getOffset() + token.getText().length() <= text.length()
                && text.startsWith(token.getText(), token.getOffset());
    }
}
