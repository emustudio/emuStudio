/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.Charset;

/**
 * Provides CP437 glyphs in the display's native cell size.
 */
final class CharacterRom {
    private static final char[] CP437 = characters();
    final int width, height;
    private final int[][] glyphs = new int[256][];

    CharacterRom(boolean monochrome) {
        width = monochrome ? 9 : 8;
        height = monochrome ? 14 : 8;
        String file = monochrome ? "MDA9.F14" : "Px437_IBM_CGA.ttf";
        try (var input = CharacterRom.class.getResourceAsStream(file)) {
            if (input == null) throw new IOException("Missing " + file);
            if (monochrome) {
                loadMda(input.readAllBytes());
            } else {
                loadCga(Font.createFont(Font.TRUETYPE_FONT, input).deriveFont((float) height));
            }
        } catch (IOException | FontFormatException failure) {
            throw new IllegalStateException("Cannot load IBM display font " + file, failure);
        }
    }

    char character(int code) {
        return CP437[code];
    }

    int[] glyph(int code) {
        return glyphs[code];
    }

    private void loadMda(byte[] bitmap) throws IOException {
        if (bitmap.length != glyphs.length * height) throw new IOException("Invalid MDA bitmap size");
        for (int code = 0; code < glyphs.length; code++) {
            int[] rows = new int[height];
            for (int y = 0; y < height; y++) {
                // ROM rows store the leftmost dot in the high bit.
                int dots = Integer.reverse(bitmap[code * height + y] & 0xff) >>> 24;
                // The adapter repeats the eighth dot for these box and block characters.
                rows[y] = code >= 0xc0 && code <= 0xdf ? dots | ((dots & 0x80) << 1) : dots;
            }
            glyphs[code] = rows;
        }
    }

    private void loadCga(Font font) {
        BufferedImage tile = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY);
        Graphics2D g = tile.createGraphics();
        try {
            g.setFont(font);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            int baseline = height - g.getFontMetrics().getDescent();
            for (int code = 0; code < glyphs.length; code++) {
                g.setColor(Color.BLACK);
                g.fillRect(0, 0, width, height);
                g.setColor(Color.WHITE);
                g.drawString(String.valueOf(CP437[code]), 0, baseline);
                int[] rows = new int[height];
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        if ((tile.getRGB(x, y) & 1) != 0) rows[y] |= 1 << x;
                    }
                }
                glyphs[code] = rows;
            }
        } finally {
            g.dispose();
        }
    }

    private static char[] characters() {
        byte[] bytes = new byte[256];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) i;
        char[] result = new String(bytes, Charset.forName("IBM437")).toCharArray();
        " ☺☻♥♦♣♠•◘○◙♂♀♪♫☼►◄↕‼¶§▬↨↑↓→←∟↔▲▼".getChars(0, 32, result, 0);
        result[127] = '⌂';
        return result;
    }
}
