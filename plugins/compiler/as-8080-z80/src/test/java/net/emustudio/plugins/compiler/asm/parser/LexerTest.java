/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.parser;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Test;

import static net.emustudio.plugins.compiler.asm.As8080Lexer.*;

public class LexerTest extends AbstractCommonParserTest {
    public LexerTest(Dialect dialect) {
        super(dialect);
    }

    @Test
    public void testParseEols() {
        assertTokenTypes("\n\n\n\n\n", EOL, EOL, EOL, EOL, EOL, EOF);
    }

    @Test
    public void testParseError2() {
        assertTokenTypes("0x 9o 22b", ERROR, WS, ERROR, WS, ERROR, EOF);
    }

    @Test
    public void testParseHex1() {
        assertTokenTypes(
                "0x1 0x0 -0x5f -0xFffF 0x1BC",
                LIT_HEXNUMBER_1, WS, LIT_HEXNUMBER_1, WS, OP_SUBTRACT, LIT_HEXNUMBER_1, WS, OP_SUBTRACT, LIT_HEXNUMBER_1,
                WS, LIT_HEXNUMBER_1, EOF
        );
    }

    @Test
    public void testParseHex2() {
        assertTokenTypes(
                "1h 0h -5Fh -FFFFh 1BCh 5h -5h",
                LIT_HEXNUMBER_2, WS, LIT_HEXNUMBER_2, WS, OP_SUBTRACT, LIT_HEXNUMBER_2, WS, OP_SUBTRACT, LIT_HEXNUMBER_2,
                WS, LIT_HEXNUMBER_2, WS, LIT_HEXNUMBER_2, WS, OP_SUBTRACT, LIT_HEXNUMBER_2, EOF
        );
    }

    @Test
    public void testParseDecimal() {
        assertTokenTypes(
                "0 1 -2 3 -4 5 66 999",
                LIT_NUMBER, WS, LIT_NUMBER, WS, OP_SUBTRACT, LIT_NUMBER, WS, LIT_NUMBER, WS, OP_SUBTRACT, LIT_NUMBER,
                WS, LIT_NUMBER, WS, LIT_NUMBER, WS, LIT_NUMBER, EOF
        );
    }

    @Test
    public void testParseOctal() {
        assertTokenTypes(
                "-6o 7q 11q -345O",
                OP_SUBTRACT, LIT_OCTNUMBER, WS, LIT_OCTNUMBER, WS, LIT_OCTNUMBER, WS, OP_SUBTRACT, LIT_OCTNUMBER, EOF);
    }

    @Test
    public void testParseBinary() {
        assertTokenTypes("10101010101010101010110b", LIT_BINNUMBER, EOF);
    }

    @Test
    public void testParseString1() {
        assertTokenTypes("'' 'sss'", LIT_STRING_1, WS, LIT_STRING_1, EOF);
        assertTokenTypes("'\nsss'", LIT_STRING_1, EOF);
    }

    @Test
    public void testParseString2() {
        assertTokenTypes("\"\" \"sss\"", LIT_STRING_2, WS, LIT_STRING_2, EOF);
        assertTokenTypes("\"\nsss\"", LIT_STRING_2, EOF);
    }

    @Test
    public void testParseString1Error() {
        assertTokenTypes("'open", ERROR, EOF);
    }

    @Test
    public void testParseString2Error() {
        assertTokenTypes("\"open", ERROR, EOF);
    }

    @Test
    public void testParseComment1() {
        assertTokenTypes("// comment fun1", COMMENT, EOF);
        assertTokenTypes("# comment fun1", COMMENT, EOF);
        assertTokenTypes("; comment fun1", COMMENT, EOF);
    }

    @Test
    public void testParseComment2() {
        assertTokenTypes("/*\n*\n* comment fun1\n\n*/", COMMENT2, EOF);
    }

    @Test
    public void testSeparators() {
        assertTokenTypes("(),", SEP_LPAR, SEP_RPAR, SEP_COMMA, EOF);
    }

    @Test
    public void testIdentifier() {
        assertTokenTypes("u @ ? _", ID_IDENTIFIER, WS, ID_IDENTIFIER, WS, ID_IDENTIFIER, WS, ID_IDENTIFIER, EOF);
        assertTokenTypes("a@ abc ZZ_ H005", ID_IDENTIFIER, WS, ID_IDENTIFIER, WS, ID_IDENTIFIER, WS, ID_IDENTIFIER, EOF);
    }

    @Test
    public void testLabel() {
        assertTokenTypes("u: @: ?: _:", ID_LABEL, WS, ID_LABEL, WS, ID_LABEL, WS, ID_LABEL, EOF);
        assertTokenTypes("a@: abc: ZZ_: H005:", ID_LABEL, WS, ID_LABEL, WS, ID_LABEL, WS, ID_LABEL, EOF);
        assertTokenTypes("a:", ID_LABEL, EOF);
    }
}
