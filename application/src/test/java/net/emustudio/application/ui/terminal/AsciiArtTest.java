/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class AsciiArtTest {
    private static final long LETTER_A = 0x003C42427E424200L; // of ZX Spectrum
    private static final int WHITE = 0xFFFFFF;
    private static final int BLUE = 0x0000C0;

    private final AsciiArt art = new AsciiArt();

    static void drawA(int[] pixels, int width, int tileX, int tileY, int ink, int paper) {
        for (int i = 0; i < 64; i++) {
            pixels[(tileY * 8 + i / 8) * width + tileX * 8 + i % 8] = (LETTER_A >>> (63 - i) & 1) != 0 ? ink : paper;
        }
    }

    @Test
    public void testLetterIsRecognizedWithItsColors() {
        int[] pixels = new int[64];
        drawA(pixels, 8, 0, 0, BLUE, WHITE);

        art.draw(pixels, 8, 8, 2, 1);

        assertEquals("A ", text());
        assertEquals(BLUE, art.getForeground(0, 0));
        assertEquals(WHITE, art.getBackground(0, 0));
        assertEquals(WHITE, art.getBackground(1, 0));
    }

    @Test
    public void testInverseLetterIsRecognized() {
        int[] pixels = new int[64];
        drawA(pixels, 8, 0, 0, WHITE, BLUE);

        art.draw(pixels, 8, 8, 2, 1);

        assertEquals("A ", text());
        assertEquals(WHITE, art.getForeground(0, 0));
        assertEquals(BLUE, art.getBackground(0, 0));
    }

    @Test
    public void testEveryLineOfTextIsShownWhenPictureIsEnlarged() {
        int[] pixels = new int[8 * 192];
        for (int line = 0; line < 24; line++) {
            drawA(pixels, 8, 0, line, WHITE, 0);
        }

        for (int rows = 24; rows <= 60; rows++) {
            art.draw(pixels, 8, 192, 2, rows);
            assertEquals(rows + " rows", 24, text().chars().filter(c -> c == 'A').count());
        }
    }

    @Test
    public void testLinesOfTextAreLeftOutWhenPictureIsReduced() {
        int[] pixels = new int[8 * 192];
        for (int line = 0; line < 24; line++) {
            drawA(pixels, 8, 0, line, WHITE, 0);
        }

        art.draw(pixels, 8, 192, 2, 20);

        assertEquals("A \n".repeat(20).trim(), text().trim());
    }

    @Test
    public void testShapesAreDrawnBySimilarCharacters() {
        int[] pixels = new int[12 * 8];
        for (int i = 0; i < 4; i++) {
            pixels[4 * 12 + i] = WHITE; // horizontal line
        }
        for (int y = 0; y < 8; y++) {
            pixels[y * 12 + 5] = pixels[y * 12 + 6] = WHITE; // vertical line
            pixels[y * 12 + 11 - y / 2] = WHITE; // rising line
        }

        art.draw(pixels, 12, 8, 3, 1);

        assertEquals("-|/", text());
    }

    @Test
    public void testCrossingLinesAreNotLetters() {
        int[] pixels = new int[96 * 72];
        for (int y = 0; y < 72; y++) {
            for (int x = 0; x < 96; x++) {
                if (x % 24 == 5 || y % 32 == 4) {
                    pixels[y * 96 + x] = WHITE;
                }
            }
        }

        art.draw(pixels, 96, 72, 24, 9);

        String line = "-+----".repeat(4);
        String space = " |    ".repeat(4) + "\n";
        assertEquals(line + "\n" + space.repeat(3) + line + "\n" + space.repeat(3) + line, text());
    }

    @Test
    public void testAreaOfOneColorIsBackground() {
        int[] pixels = new int[64];
        Arrays.fill(pixels, BLUE);

        art.draw(pixels, 8, 8, 2, 1);

        assertEquals("  ", text());
        assertEquals(BLUE, art.getBackground(1, 0));
    }

    private String text() {
        StringBuilder text = new StringBuilder();
        for (int row = 0; row < art.getRows(); row++) {
            if (row > 0) {
                text.append('\n');
            }
            for (int column = 0; column < art.getColumns(); column++) {
                text.append(art.getChar(column, row));
            }
        }
        return text.toString();
    }
}
