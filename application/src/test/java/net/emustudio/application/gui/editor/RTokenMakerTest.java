/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.Token;
import org.fife.ui.rsyntaxtextarea.TokenTypes;
import org.junit.Test;

import javax.swing.text.Segment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.util.Map.entry;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RTokenMakerTest {

    @Test
    public void emuStudioTokenTypesMapToEditorTokenTypes() {
        Map<Integer, Integer> expected = Map.ofEntries(
                entry(Token.RESERVED, TokenTypes.RESERVED_WORD),
                entry(Token.PREPROCESSOR, TokenTypes.PREPROCESSOR),
                entry(Token.BLOCK_START, TokenTypes.PREPROCESSOR),
                entry(Token.BLOCK_END, TokenTypes.PREPROCESSOR),
                entry(Token.REGISTER, TokenTypes.RESERVED_WORD_2),
                entry(Token.SEPARATOR, TokenTypes.SEPARATOR),
                entry(Token.OPERATOR, TokenTypes.OPERATOR),
                entry(Token.COMMENT, TokenTypes.COMMENT_MARKUP),
                entry(Token.LITERAL, TokenTypes.LITERAL_NUMBER_DECIMAL_INT),
                entry(Token.IDENTIFIER, TokenTypes.IDENTIFIER),
                entry(Token.LABEL, TokenTypes.ANNOTATION),
                entry(Token.ERROR, TokenTypes.ERROR_IDENTIFIER),
                entry(Token.EOF, TokenTypes.NULL),
                entry(Token.WHITESPACE, TokenTypes.WHITESPACE),
                entry(0xFFFF, TokenTypes.WHITESPACE));

        Map<Integer, Integer> actual = new HashMap<>();
        expected.keySet().forEach(type -> actual.put(type, RTokenMaker.getTokenMakerType(type)));

        assertEquals(expected, actual);
    }

    @Test
    public void lexesLineUntilEofAtDocumentOffsets() {
        ScriptedLexer lexer = new ScriptedLexer(
                new Token(Token.RESERVED, 0, "LD"),
                new Token(Token.WHITESPACE, 2, " "),
                new Token(Token.REGISTER, 3, "BC"),
                new Token(Token.EOF, 5, ""),
                new Token(Token.IDENTIFIER, 0, "LD"));

        List<String> spans = tokenize(lexer, line("LD BC"), 100);

        assertEquals("LD BC", lexer.lastInput);
        assertEquals(List.of(
                span(TokenTypes.RESERVED_WORD, "LD", 100),
                span(TokenTypes.WHITESPACE, " ", 102),
                span(TokenTypes.RESERVED_WORD_2, "BC", 103)), spans);
    }

    @Test
    public void textSkippedByLexerBecomesErrorTokens() {
        ScriptedLexer lexer = new ScriptedLexer(
                new Token(Token.IDENTIFIER, 2, "AB"),
                new Token(Token.IDENTIFIER, 6, "CD"));

        List<String> spans = tokenize(lexer, line("??AB__CD"), 0);

        assertEquals(List.of(
                span(TokenTypes.ERROR_CHAR, "??", 0),
                span(TokenTypes.IDENTIFIER, "AB", 2),
                span(TokenTypes.ERROR_CHAR, "__", 4),
                span(TokenTypes.IDENTIFIER, "CD", 6)), spans);
    }

    @Test
    public void adjacentReservedPunctuationPaintsAsOneSpanButBracketsStaySeparate() {
        ScriptedLexer lexer = new ScriptedLexer(
                new Token(Token.RESERVED, 0, "+"),
                new Token(Token.RESERVED, 1, ">"),
                new Token(Token.BLOCK_START, 2, "["),
                new Token(Token.RESERVED, 3, "-"),
                new Token(Token.RESERVED, 4, "."),
                new Token(Token.BLOCK_END, 5, "]"),
                new Token(Token.COMMENT, 6, "note"));
        Segment lineInSharedBuffer = new Segment("xx+>[-.]note".toCharArray(), 2, 10);

        List<String> spans = tokenize(lexer, lineInSharedBuffer, 50);

        assertEquals(List.of(
                span(TokenTypes.RESERVED_WORD, "+>", 50),
                span(TokenTypes.PREPROCESSOR, "[", 52),
                span(TokenTypes.RESERVED_WORD, "-.", 53),
                span(TokenTypes.PREPROCESSOR, "]", 55),
                span(TokenTypes.COMMENT_MARKUP, "note", 56)), spans);
    }

    @Test
    public void nullAndEmptyTokensAreSkipped() {
        ScriptedLexer lexer = new ScriptedLexer(
                null,
                new Token(Token.IDENTIFIER, 0, ""),
                new Token(Token.IDENTIFIER, 0, "OK"));

        List<String> spans = tokenize(lexer, line("OK"), 0);

        assertEquals(List.of(span(TokenTypes.IDENTIFIER, "OK", 0)), spans);
    }

    @Test
    public void failingLexerStopsAtFirstFailure() {
        LexicalAnalyzer lexer = mock(LexicalAnalyzer.class);
        when(lexer.hasNext()).thenReturn(true, true, false);
        when(lexer.next()).thenThrow(new IllegalStateException("broken lexer")).thenReturn(new Token(Token.IDENTIFIER, 0, "X"));

        List<String> spans = tokenize(lexer, line("X"), 0);

        assertEquals(List.of(), spans);
    }

    @Test
    public void lexerThatCannotResetProducesEmptyLine() {
        LexicalAnalyzer lexer = mock(LexicalAnalyzer.class);
        doThrow(new IllegalStateException("broken lexer")).when(lexer).reset(any(), anyInt(), anyInt());
        when(lexer.hasNext()).thenReturn(true, false);
        when(lexer.next()).thenReturn(new Token(Token.IDENTIFIER, 0, "X"));

        List<String> spans = tokenize(lexer, line("X"), 0);

        assertEquals(List.of(), spans);
    }

    @Test
    public void eachLineStartsFreshTokenList() {
        ScriptedLexer lexer = new ScriptedLexer(
                new Token(Token.IDENTIFIER, 0, "first"),
                new Token(Token.IDENTIFIER, 0, "second"));
        RTokenMaker maker = new RTokenMaker(new CompilerStub(lexer));
        spans(maker, line("first"), 0);

        List<String> spans = spans(maker, line("second"), 6);

        assertEquals(List.of(span(TokenTypes.IDENTIFIER, "second", 6)), spans);
    }

    private static String span(int type, String text, int offset) {
        return "type " + type + " '" + text + "' at " + offset;
    }

    private static Segment line(String text) {
        return new Segment(text.toCharArray(), 0, text.length());
    }

    private static List<String> tokenize(LexicalAnalyzer lexer, Segment line, int startOffset) {
        return spans(new RTokenMaker(new CompilerStub(lexer)), line, startOffset);
    }

    private static List<String> spans(RTokenMaker maker, Segment line, int startOffset) {
        List<String> spans = new ArrayList<>();
        var token = maker.getTokenList(line, TokenTypes.NULL, startOffset);
        while (token.getType() != TokenTypes.NULL) {
            spans.add(span(token.getType(), token.getLexeme(), token.getOffset()));
            token = token.getNextToken();
            assertNotNull("token list must end with a NULL token", token);
        }
        return spans;
    }
}
