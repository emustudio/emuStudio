/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.api;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class TapeSymbolTest {

    @Test
    public void testGuessReadsNumbersWithNumbersSyntax() {
        assertEquals(TapeSymbol.fromInt(5), TapeSymbol.guess(" 5 "));
        assertEquals(TapeSymbol.fromInt(-12), TapeSymbol.guess("-12"));
        assertEquals(TapeSymbol.fromInt(31), TapeSymbol.guess("0x1F"));
        assertEquals(TapeSymbol.fromInt(5), TapeSymbol.guess("101b"));
    }

    @Test
    public void testGuessReadsStrings() {
        assertEquals(TapeSymbol.fromString("hello"), TapeSymbol.guess("hello"));
        assertEquals(TapeSymbol.fromString("5"), TapeSymbol.guess("'5'"));
        assertEquals(TapeSymbol.fromString(" a"), TapeSymbol.guess("\" a\""));
        assertSame(TapeSymbol.EMPTY, TapeSymbol.guess("  "));
    }

    @Test
    public void testToTextIsReadBackAsTheSameSymbol() {
        for (TapeSymbol symbol : new TapeSymbol[]{
                TapeSymbol.fromInt(-3), TapeSymbol.fromString("x"), TapeSymbol.fromString("12"),
                TapeSymbol.fromString("'q'"), TapeSymbol.fromString(" a"), TapeSymbol.fromString("1Fh")
        }) {
            assertEquals(symbol, TapeSymbol.guess(symbol.toText()));
        }
        assertEquals("'12'", TapeSymbol.fromString("12").toText());
        assertEquals("x", TapeSymbol.fromString("x").toText());
    }
}
