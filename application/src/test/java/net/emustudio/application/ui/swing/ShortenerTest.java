/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ShortenerTest {
    private FontMetrics metrics;

    @Before
    public void setUp() {
        metrics = new JLabel().getFontMetrics(new Font(Font.DIALOG, Font.PLAIN, 18));
    }

    @Test
    public void testTextThatFitsIsUnchanged() {
        String text = "HelloWorld";
        assertEquals(text, Shortener.shortenToFit(text, metrics, metrics.stringWidth(text)));
    }

    @Test
    public void testTextIsCutInTheMiddle() {
        String text = "This is a very long string that needs to be shortened";
        String shortened = Shortener.shortenToFit(text, metrics, metrics.stringWidth(text) / 2);
        int dots = shortened.indexOf("...");
        assertTrue(dots > 0);
        assertTrue(text.startsWith(shortened.substring(0, dots)));
        assertTrue(text.endsWith(shortened.substring(dots + 3)));
    }

    @Test
    public void testTextFitsEveryAvailableWidth() {
        for (String text : new String[]{"WWWiiiiiiiiiiiiiiiiWWW", "文件名称需要缩短", "مرحبا بالعالم", "", "W"}) {
            for (int width = 0; width <= 160; width++) {
                String shortened = Shortener.shortenToFit(text, metrics, width);
                assertTrue("Text exceeds width " + width + ": " + shortened, metrics.stringWidth(shortened) <= width);
            }
        }
    }

    @Test
    public void testNonPositiveWidthProducesEmptyText() {
        assertEquals("", Shortener.shortenToFit("HelloWorld", metrics, 0));
        assertEquals("", Shortener.shortenToFit("HelloWorld", metrics, -36));
    }

    @Test
    public void testShorteningPreservesCompleteUnicodeCharacters() {
        for (String character : new String[]{
                "\uD83D\uDE00", "e\u0301", "\uD83D\uDC69\u200D\uD83D\uDCBB",
                "\uD83D\uDC69\uD83C\uDFFD", "\uD83D\uDC69\uD83C\uDFFD\u200D\uD83D\uDCBB"
        }) {
            String full = character.repeat(12);
            for (int width = 0; width < 120; width++) {
                String text = Shortener.shortenToFit(full, metrics, width);
                int dots = text.indexOf("...");
                if (dots >= 0) {
                    assertEquals(0, dots % character.length());
                    assertEquals(0, (text.length() - dots - 3) % character.length());
                } else {
                    assertTrue(text.equals(full) || text.isEmpty() || text.equals(".") || text.equals(".."));
                }
            }
        }
    }

    @Test
    public void testLongTextIsShortened() {
        String shortened = Shortener.shortenToFit("W".repeat(100_000), metrics, 30_000);
        assertTrue(shortened.contains("..."));
        assertTrue(metrics.stringWidth(shortened) <= 30_000);
    }

    @Test
    public void testOnlyThePaintedTextIsShortened() {
        String text = "a-tape-with-a-very-long-name.tap";
        Shortener shortener = new Shortener();
        JLabel label = new JLabel(text) {
            @Override
            public String getText() {
                return (shortener == null) ? super.getText() : shortener.text(super.getText());
            }
        };
        label.setSize(metrics.stringWidth(text) / 3, 20);
        shortener.paint(label, () -> assertTrue(label.getText(), label.getText().contains("...")));
        assertEquals(text, label.getText());
    }
}
