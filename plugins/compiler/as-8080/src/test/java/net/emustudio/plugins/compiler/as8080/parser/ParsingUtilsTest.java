/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.parser;

import net.emustudio.plugins.compiler.as8080.ParsingUtils;
import net.emustudio.plugins.compiler.as8080.Utils;
import org.antlr.v4.runtime.Token;
import org.junit.Assert;
import org.junit.Test;

import java.util.List;

import static net.emustudio.plugins.compiler.as8080.As8080Parser.*;
import static net.emustudio.plugins.compiler.as8080.Utils.assertTokenTypes;
import static net.emustudio.plugins.compiler.as8080.Utils.getTokens;
import static org.junit.Assert.assertEquals;

public class ParsingUtilsTest {

    @Test
    public void testParseLitString() {
        List<Token> tokens = getTokens("'te\"x\"t1' \"te'x't2\"");
        Utils.assertTokenTypes(tokens, LIT_STRING_1, WS, LIT_STRING_2, EOF);
        Assert.assertEquals("te\"x\"t1", ParsingUtils.parseLitString(tokens.get(0)));
        assertEquals("te'x't2", ParsingUtils.parseLitString(tokens.get(2)));
    }

    @Test
    public void testParseLitHex1() {
        List<Token> tokens = getTokens("0x22F 0XAA55");
        assertTokenTypes(tokens, LIT_HEXNUMBER_1, WS, LIT_HEXNUMBER_1, EOF);
        assertEquals(0x22F, ParsingUtils.parseLitNumber(tokens.get(0)));
        assertEquals(0xAA55, ParsingUtils.parseLitNumber(tokens.get(2)));
    }

    @Test
    public void testParseLitHex2() {
        List<Token> tokens = getTokens("022Fh AA55H");
        assertTokenTypes(tokens, LIT_HEXNUMBER_2, WS, LIT_HEXNUMBER_2, EOF);
        assertEquals(0x22F, ParsingUtils.parseLitNumber(tokens.get(0)));
        assertEquals(0xAA55, ParsingUtils.parseLitNumber(tokens.get(2)));
    }

    @Test
    public void testParseLitOct() {
        List<Token> tokens = getTokens("22q 55O 77Q 001o");
        assertTokenTypes(
                tokens,
                LIT_OCTNUMBER, WS, LIT_OCTNUMBER, WS, LIT_OCTNUMBER, WS, LIT_OCTNUMBER, EOF
        );
        assertEquals(18, ParsingUtils.parseLitNumber(tokens.get(0)));
        assertEquals(45, ParsingUtils.parseLitNumber(tokens.get(2)));
        assertEquals(63, ParsingUtils.parseLitNumber(tokens.get(4)));
        assertEquals(1, ParsingUtils.parseLitNumber(tokens.get(6)));
    }

    @Test
    public void testParseLitDec() {
        List<Token> tokens = getTokens("22 55 00");
        assertTokenTypes(
                tokens,
                LIT_NUMBER, WS, LIT_NUMBER, WS, LIT_NUMBER, EOF
        );
        assertEquals(22, ParsingUtils.parseLitNumber(tokens.get(0)));
        assertEquals(55, ParsingUtils.parseLitNumber(tokens.get(2)));
        assertEquals(0, ParsingUtils.parseLitNumber(tokens.get(4)));
    }

    @Test
    public void testParseLitBin() {
        List<Token> tokens = getTokens("000b 0101101b 111b");
        assertTokenTypes(
                tokens,
                LIT_BINNUMBER, WS, LIT_BINNUMBER, WS, LIT_BINNUMBER, EOF
        );
        assertEquals(0, ParsingUtils.parseLitNumber(tokens.get(0)));
        assertEquals(45, ParsingUtils.parseLitNumber(tokens.get(2)));
        assertEquals(7, ParsingUtils.parseLitNumber(tokens.get(4)));
    }
}
