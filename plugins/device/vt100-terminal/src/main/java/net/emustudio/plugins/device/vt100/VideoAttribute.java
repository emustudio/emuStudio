/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import java.awt.*;
import java.util.List;

/**
 * Packed video attribute of a terminal cell: foreground color index in bits 0-7, background color index
 * in bits 8-15 and rendition flags in bits 16-23.
 *
 * @see <a href="https://graphcomp.com/info/specs/ansi_col.html">ANSI Color Specification</a>
 */
public final class VideoAttribute {
    public static final int BOLD = 1 << 16;
    public static final int DIM = 1 << 17;
    public static final int ITALIC = 1 << 18;
    public static final int UNDERLINE = 1 << 19;
    public static final int BLINK = 1 << 20;
    public static final int INVERSE = 1 << 21;
    public static final int HIDDEN = 1 << 22;
    public static final int STRIKETHROUGH = 1 << 23;

    private static final int DEFAULT_FOREGROUND = 7;
    private static final int DEFAULT_BACKGROUND = 0;
    static final int DEFAULT = DEFAULT_FOREGROUND | DEFAULT_BACKGROUND << 8;

    // SGR n sets FLAGS[n]; SGR 20+n clears it
    private static final int[] FLAGS = {0, BOLD, DIM, ITALIC, UNDERLINE, BLINK, BLINK, INVERSE, HIDDEN, STRIKETHROUGH};
    private static final Color[] PALETTE = createPalette();

    private VideoAttribute() {
    }

    public static boolean has(int attribute, int flag) {
        return (attribute & flag) != 0;
    }

    static int selectGraphicRendition(int attribute, List<Integer> params) {
        if (params.isEmpty()) {
            return DEFAULT;
        }
        for (int i = 0; i < params.size(); i++) {
            int p = params.get(i);
            if (p == 0) {
                attribute = DEFAULT;
            } else if (p < FLAGS.length) {
                attribute |= FLAGS[p];
            } else if (p == 22) {
                attribute &= ~(BOLD | DIM);
            } else if (p > 22 && p < 30 && p != 26) {
                attribute &= ~FLAGS[p - 20];
            } else if (p >= 30 && p <= 37) {
                attribute = withForeground(attribute, p - 30);
            } else if (p >= 40 && p <= 47) {
                attribute = withBackground(attribute, p - 40);
            } else if (p >= 90 && p <= 97) {
                attribute = withForeground(attribute, p - 90 + 8);
            } else if (p >= 100 && p <= 107) {
                attribute = withBackground(attribute, p - 100 + 8);
            } else if (p == 39) {
                attribute = withForeground(attribute, DEFAULT_FOREGROUND);
            } else if (p == 49) {
                attribute = withBackground(attribute, DEFAULT_BACKGROUND);
            } else if ((p == 38 || p == 48) && i + 2 < params.size() && params.get(i + 1) == 5) {
                int color = params.get(i + 2);
                if (color < PALETTE.length) {
                    attribute = p == 38 ? withForeground(attribute, color) : withBackground(attribute, color);
                }
                i += 2;
            } else if ((p == 38 || p == 48) && i + 4 < params.size() && params.get(i + 1) == 2) {
                i += 4; // true color is not supported
            }
        }
        return attribute;
    }

    public static Color foregroundColor(int attribute) {
        int index = has(attribute, INVERSE) ? background(attribute) : foreground(attribute);
        if (has(attribute, BOLD) && index < 8) {
            index += 8;
        }
        Color color = PALETTE[index];
        if (has(attribute, DIM)) {
            return new Color(color.getRed() / 2, color.getGreen() / 2, color.getBlue() / 2);
        }
        return color;
    }

    public static Color backgroundColor(int attribute) {
        return PALETTE[has(attribute, INVERSE) ? foreground(attribute) : background(attribute)];
    }

    private static int foreground(int attribute) {
        return attribute & 0xFF;
    }

    private static int background(int attribute) {
        return (attribute >> 8) & 0xFF;
    }

    private static int withForeground(int attribute, int color) {
        return (attribute & ~0xFF) | color;
    }

    private static int withBackground(int attribute, int color) {
        return (attribute & ~0xFF00) | color << 8;
    }

    private static Color[] createPalette() {
        int[] ansi = {
                0x000000, 0xAA0000, 0x00AA00, 0xAAAA00, 0x0000AA, 0xAA00AA, 0x00AAAA, 0xAAAAAA,
                0x555555, 0xFF5555, 0x55FF55, 0xFFFF55, 0x5555FF, 0xFF55FF, 0x55FFFF, 0xFFFFFF
        };
        int[] levels = {0, 95, 135, 175, 215, 255};
        Color[] palette = new Color[256];
        for (int i = 0; i < 16; i++) {
            palette[i] = new Color(ansi[i]);
        }
        for (int i = 16; i < 232; i++) {
            int cube = i - 16;
            palette[i] = new Color(levels[cube / 36], levels[cube / 6 % 6], levels[cube % 6]);
        }
        for (int i = 232; i < 256; i++) {
            int gray = 8 + (i - 232) * 10;
            palette[i] = new Color(gray, gray, gray);
        }
        return palette;
    }
}
