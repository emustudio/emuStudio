/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.TokenType;
import org.fife.ui.rsyntaxtextarea.Token;
import org.junit.Test;

import javax.swing.text.Segment;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class RTokenMakerTest {

    @Test
    public void testTokensKeepTypeAndPositionInTheDocument() {
        Compiler compiler = compiler(token(TokenType.RESERVED, 0, "MOV"), token(TokenType.WHITESPACE, 3, " "),
                token(TokenType.REGISTER, 4, "A"));

        assertEquals(List.of(
                describe(Token.RESERVED_WORD, 50, "MOV"),
                describe(Token.WHITESPACE, 53, " "),
                describe(Token.RESERVED_WORD_2, 54, "A")
        ), tokenize(compiler, "MOV A"));
    }

    @Test
    public void testTextWithoutTokenIsAnError() {
        Compiler compiler = compiler(token(TokenType.IDENTIFIER, 2, "AB"), token(TokenType.IDENTIFIER, 6, "CD"));

        assertEquals(List.of(
                describe(Token.ERROR_CHAR, 50, "??"),
                describe(Token.IDENTIFIER, 52, "AB"),
                describe(Token.ERROR_CHAR, 54, "__"),
                describe(Token.IDENTIFIER, 56, "CD"),
                describe(Token.ERROR_CHAR, 58, "!")
        ), tokenize(compiler, "??AB__CD!"));
    }

    @Test
    public void testAdjacentPunctuationIsPaintedTogetherButBracketsStayAlone() {
        Compiler compiler = compiler(token(TokenType.RESERVED, 0, "+"), token(TokenType.RESERVED, 1, ">"),
                token(TokenType.RESERVED, 2, "["), token(TokenType.RESERVED, 3, "-"), token(TokenType.RESERVED, 4, "."),
                token(TokenType.RESERVED, 5, "]"));

        assertEquals(List.of(
                describe(Token.RESERVED_WORD, 50, "+>"),
                describe(Token.RESERVED_WORD, 52, "["),
                describe(Token.RESERVED_WORD, 53, "-."),
                describe(Token.RESERVED_WORD, 55, "]")
        ), tokenize(compiler, "+>[-.]"));
    }

    @Test
    public void testFailedLexerMarksTheRestOfTheLine() {
        Compiler compiler = CompilerStub.create((String line) -> {
            throw new IllegalStateException("broken lexer");
        });

        assertEquals(List.of(describe(Token.ERROR_CHAR, 50, "nop")), tokenize(compiler, "nop"));
    }

    @Test
    public void testCommentDelimiterIsFoundWithTheLexer() {
        for (String delimiter : List.of(";", "//", "#", "--")) {
            assertArrayEquals(new String[]{delimiter, null},
                    new RTokenMaker(CompilerStub.withComments(delimiter)).getLineCommentStartAndEnd(0));
        }
        assertNull(new RTokenMaker(compiler()).getLineCommentStartAndEnd(0));
    }

    private static Compiler compiler(net.emustudio.emulib.plugin.compiler.Token... tokens) {
        return CompilerStub.create(List.of(tokens));
    }

    private static net.emustudio.emulib.plugin.compiler.Token token(TokenType type, int offset, String text) {
        return new net.emustudio.emulib.plugin.compiler.Token(type, offset, text);
    }

    private static List<String> tokenize(Compiler compiler, String line) {
        Segment segment = new Segment(("xx" + line).toCharArray(), 2, line.length());
        List<String> tokens = new ArrayList<>();
        Token token = new RTokenMaker(compiler).getTokenList(segment, Token.NULL, 50);
        for (; token.isPaintable(); token = token.getNextToken()) {
            tokens.add(describe(token.getType(), token.getOffset(), token.getLexeme()));
        }
        return tokens;
    }

    private static String describe(int type, int offset, String text) {
        return type + "@" + offset + ":" + text;
    }
}
