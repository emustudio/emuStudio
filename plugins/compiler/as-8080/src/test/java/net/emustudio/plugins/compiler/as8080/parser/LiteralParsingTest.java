/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.parser;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.plugins.compiler.as8080.ast.expr.ExprString;
import org.antlr.v4.runtime.Token;
import org.junit.Test;

import java.util.List;

import static net.emustudio.plugins.compiler.as8080.As8080Parser.*;
import static net.emustudio.plugins.compiler.as8080.Utils.assertTokenTypes;
import static net.emustudio.plugins.compiler.as8080.Utils.getTokens;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;

public class LiteralParsingTest {

    @Test
    public void testStringLiteralExpressions() {
        List<Token> tokens = getTokens("'te\"x\"t1' \"te'x't2\" \"\"");
        assertTokenTypes(tokens, LIT_STRING_1, WS, LIT_STRING_2, WS, LIT_STRING_2, EOF);
        assertEquals("te\"x\"t1", new ExprString(Path.of("test"), tokens.get(0)).string);
        assertEquals("te'x't2", new ExprString(Path.of("test"), tokens.get(2)).string);
        assertEquals("", new ExprString(Path.of("test"), tokens.get(4)).string);
    }

    @Test
    public void testParseLitHex1() {
        List<Token> tokens = getTokens("0x22F 0XAA55");
        assertTokenTypes(tokens, LIT_HEXNUMBER_1, WS, LIT_HEXNUMBER_1, EOF);
        assertEquals(0x22F, Numbers.parseInt(tokens.get(0).getText()));
        assertEquals(0xAA55, Numbers.parseInt(tokens.get(2).getText()));
    }

    @Test
    public void testParseLitHex2() {
        List<Token> tokens = getTokens("022Fh AA55H");
        assertTokenTypes(tokens, LIT_HEXNUMBER_2, WS, LIT_HEXNUMBER_2, EOF);
        assertEquals(0x22F, Numbers.parseInt(tokens.get(0).getText()));
        assertEquals(0xAA55, Numbers.parseInt(tokens.get(2).getText()));
    }

    @Test
    public void testParseLitOct() {
        List<Token> tokens = getTokens("22q 55O 77Q 001o");
        assertTokenTypes(
                tokens,
                LIT_OCTNUMBER, WS, LIT_OCTNUMBER, WS, LIT_OCTNUMBER, WS, LIT_OCTNUMBER, EOF
        );
        assertEquals(18, Numbers.parseInt(tokens.get(0).getText()));
        assertEquals(45, Numbers.parseInt(tokens.get(2).getText()));
        assertEquals(63, Numbers.parseInt(tokens.get(4).getText()));
        assertEquals(1, Numbers.parseInt(tokens.get(6).getText()));
    }

    @Test
    public void testParseLitDec() {
        List<Token> tokens = getTokens("22 55 00");
        assertTokenTypes(
                tokens,
                LIT_NUMBER, WS, LIT_NUMBER, WS, LIT_NUMBER, EOF
        );
        assertEquals(22, Numbers.parseInt(tokens.get(0).getText()));
        assertEquals(55, Numbers.parseInt(tokens.get(2).getText()));
        assertEquals(0, Numbers.parseInt(tokens.get(4).getText()));
    }

    @Test
    public void testParseLitBin() {
        List<Token> tokens = getTokens("000b 0101101b 111b");
        assertTokenTypes(
                tokens,
                LIT_BINNUMBER, WS, LIT_BINNUMBER, WS, LIT_BINNUMBER, EOF
        );
        assertEquals(0, Numbers.parseInt(tokens.get(0).getText()));
        assertEquals(45, Numbers.parseInt(tokens.get(2).getText()));
        assertEquals(7, Numbers.parseInt(tokens.get(4).getText()));
    }
}
