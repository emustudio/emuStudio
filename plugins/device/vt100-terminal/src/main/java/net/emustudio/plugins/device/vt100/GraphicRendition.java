/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextAttributes.Effect;
import net.jcip.annotations.Immutable;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

/**
 * Colors and effects of the characters which will be printed, as set by the control sequence SGR.
 * <p>
 * Colors are indexes to a palette of 256 colors: 8 standard colors, 8 bright ones, the color cube 6x6x6 and 24 shades
 * of gray.
 *
 * @see <a href="https://graphcomp.com/info/specs/ansi_col.html">ANSI color specification</a>
 */
@Immutable
final class GraphicRendition {
    private static final int DEFAULT_FOREGROUND = 7;
    private static final int DEFAULT_BACKGROUND = 0;
    private static final int BRIGHT = 8; // distance of a bright color from the standard one
    private static final int[] PALETTE = createPalette();

    static final GraphicRendition DEFAULT = new GraphicRendition(
            DEFAULT_FOREGROUND, DEFAULT_BACKGROUND, EnumSet.noneOf(Effect.class), false);

    private final int foreground;
    private final int background;
    private final EnumSet<Effect> effects; // never changed
    private final boolean hidden;
    private final TextAttributes attributes;

    private GraphicRendition(int foreground, int background, EnumSet<Effect> effects, boolean hidden) {
        this.foreground = foreground;
        this.background = background;
        this.effects = effects;
        this.hidden = hidden;
        this.attributes = createAttributes(foreground, background, effects);
    }

    /**
     * Applies parameters of SGR. Unknown parameters are ignored.
     *
     * @param params parameters; if there are none, the default rendition is returned
     * @return changed copy
     */
    GraphicRendition select(List<Integer> params) {
        if (params.isEmpty()) {
            return DEFAULT;
        }
        int newForeground = foreground;
        int newBackground = background;
        EnumSet<Effect> newEffects = EnumSet.copyOf(effects);
        boolean newHidden = hidden;

        for (int i = 0; i < params.size(); i++) {
            int param = params.get(i);
            switch (param) {
                case 0:
                    newForeground = DEFAULT_FOREGROUND;
                    newBackground = DEFAULT_BACKGROUND;
                    newEffects.clear();
                    newHidden = false;
                    break;
                case 1:
                    newEffects.add(Effect.BOLD);
                    break;
                case 2:
                    newEffects.add(Effect.DIM);
                    break;
                case 3:
                    newEffects.add(Effect.ITALIC);
                    break;
                case 4:
                    newEffects.add(Effect.UNDERLINE);
                    break;
                case 5: // slow
                case 6: // rapid
                    newEffects.add(Effect.BLINK);
                    break;
                case 7:
                    newEffects.add(Effect.INVERSE);
                    break;
                case 8:
                    newHidden = true;
                    break;
                case 9:
                    newEffects.add(Effect.STRIKETHROUGH);
                    break;
                case 22:
                    newEffects.remove(Effect.BOLD);
                    newEffects.remove(Effect.DIM);
                    break;
                case 23:
                    newEffects.remove(Effect.ITALIC);
                    break;
                case 24:
                    newEffects.remove(Effect.UNDERLINE);
                    break;
                case 25:
                    newEffects.remove(Effect.BLINK);
                    break;
                case 27:
                    newEffects.remove(Effect.INVERSE);
                    break;
                case 28:
                    newHidden = false;
                    break;
                case 29:
                    newEffects.remove(Effect.STRIKETHROUGH);
                    break;
                case 38:
                    newForeground = extendedColor(params, i, newForeground);
                    i += extendedColorLength(params, i);
                    break;
                case 39:
                    newForeground = DEFAULT_FOREGROUND;
                    break;
                case 48:
                    newBackground = extendedColor(params, i, newBackground);
                    i += extendedColorLength(params, i);
                    break;
                case 49:
                    newBackground = DEFAULT_BACKGROUND;
                    break;
                default:
                    if (param >= 30 && param <= 37) {
                        newForeground = param - 30;
                    } else if (param >= 40 && param <= 47) {
                        newBackground = param - 40;
                    } else if (param >= 90 && param <= 97) {
                        newForeground = param - 90 + BRIGHT;
                    } else if (param >= 100 && param <= 107) {
                        newBackground = param - 100 + BRIGHT;
                    }
                    break;
            }
        }
        return new GraphicRendition(newForeground, newBackground, newEffects, newHidden);
    }

    /**
     * @return colors and effects for a text screen
     */
    TextAttributes getAttributes() {
        return attributes;
    }

    /**
     * @return true if printed characters should not be visible
     */
    boolean isHidden() {
        return hidden;
    }

    /**
     * Counts parameters which follow 38 or 48: {@code 5;n} is an indexed color, {@code 2;r;g;b} a direct one.
     */
    private static int extendedColorLength(List<Integer> params, int index) {
        int remaining = params.size() - index - 1;
        int mode = (remaining > 0) ? params.get(index + 1) : 0;
        if (mode == 5 && remaining >= 2) {
            return 2;
        }
        return (mode == 2 && remaining >= 4) ? 4 : 0;
    }

    /**
     * Returns the indexed color after 38 or 48. Direct colors are not supported, so they keep the current color.
     */
    private static int extendedColor(List<Integer> params, int index, int current) {
        if (extendedColorLength(params, index) != 2) {
            return current;
        }
        int color = params.get(index + 2);
        return (color < PALETTE.length) ? color : current;
    }

    private static TextAttributes createAttributes(int foreground, int background, EnumSet<Effect> effects) {
        // Bold brightens the color in which characters are drawn; if the colors are exchanged, it is the background
        boolean bold = effects.contains(Effect.BOLD);
        boolean inverse = effects.contains(Effect.INVERSE);
        int shownForeground = (bold && !inverse) ? brighten(foreground) : foreground;
        int shownBackground = (bold && inverse) ? brighten(background) : background;
        return TextAttributes.DEFAULT
                .withForeground(PALETTE[shownForeground])
                .withBackground(PALETTE[shownBackground])
                .withEffects(effects.toArray(new Effect[0]));
    }

    private static int brighten(int color) {
        return (color < BRIGHT) ? color + BRIGHT : color;
    }

    private static int[] createPalette() {
        int[] palette = Arrays.copyOf(new int[]{
                0x000000, 0xAA0000, 0x00AA00, 0xAAAA00, 0x0000AA, 0xAA00AA, 0x00AAAA, 0xAAAAAA,
                0x555555, 0xFF5555, 0x55FF55, 0xFFFF55, 0x5555FF, 0xFF55FF, 0x55FFFF, 0xFFFFFF
        }, 256);
        int[] levels = {0, 95, 135, 175, 215, 255};
        for (int i = 16; i < 232; i++) {
            int cube = i - 16;
            palette[i] = (levels[cube / 36] << 16) | (levels[cube / 6 % 6] << 8) | levels[cube % 6];
        }
        for (int i = 232; i < palette.length; i++) {
            palette[i] = (8 + (i - 232) * 10) * 0x010101;
        }
        return palette;
    }
}
