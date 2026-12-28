/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.bundle.LanternaThemes;
import com.googlecode.lanterna.graphics.SimpleTheme;
import com.googlecode.lanterna.graphics.Theme;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextAttributes;

import java.util.EnumSet;
import java.util.Set;

/**
 * Look of {@link Style styles} and {@link TextAttributes} in a terminal.
 */
final class TerminalStyles {
    static final TextColor HIGHLIGHT_BACKGROUND = TextColor.ANSI.YELLOW_BRIGHT;
    static final TextColor MUTED = TextColor.ANSI.BLACK_BRIGHT;
    static final Theme DISABLED = new SimpleTheme(
            MUTED, LanternaThemes.getDefaultTheme().getDefaultDefinition().getNormal().getBackground()
    );
    private static final boolean TRUE_COLOR = trueColor(System.getenv("COLORTERM"));

    private TerminalStyles() {
    }

    /**
     * Returns the color of styled text.
     *
     * @param styles styles
     * @return color; null for the color of the theme
     */
    static TextColor foreground(Set<Style> styles) {
        if (styles.contains(Style.ERROR)) {
            return TextColor.ANSI.RED;
        }
        if (styles.contains(Style.HIGHLIGHT)) {
            return TextColor.ANSI.BLUE;
        }
        if (styles.contains(Style.MUTED)) {
            return MUTED;
        }
        return null;
    }

    /**
     * Returns the effects of styled text.
     *
     * @param styles styles
     * @return effects
     */
    static EnumSet<SGR> effects(Set<Style> styles) {
        EnumSet<SGR> effects = EnumSet.noneOf(SGR.class);
        if (styles.contains(Style.BOLD) || styles.contains(Style.HIGHLIGHT)) {
            effects.add(SGR.BOLD);
        }
        return effects;
    }

    /**
     * Returns a terminal color of an RGB color. Terminals which do not tell that they show all colors get the closest
     * color of the 256 standard ones.
     *
     * @param rgb color as 0xRRGGBB
     * @return terminal color
     */
    static TextColor color(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return TRUE_COLOR ? new TextColor.RGB(r, g, b) : TextColor.Indexed.fromRGB(r, g, b);
    }

    /**
     * Returns the effects of a character of a text screen.
     *
     * @param attributes attributes
     * @return effects
     */
    static EnumSet<SGR> effects(TextAttributes attributes) {
        EnumSet<SGR> effects = EnumSet.noneOf(SGR.class);
        for (TextAttributes.Effect effect : attributes.getEffects()) {
            switch (effect) {
                case BOLD:
                    effects.add(SGR.BOLD);
                    break;
                case ITALIC:
                    effects.add(SGR.ITALIC);
                    break;
                case UNDERLINE:
                    effects.add(SGR.UNDERLINE);
                    break;
                case STRIKETHROUGH:
                    effects.add(SGR.CROSSED_OUT);
                    break;
                case BLINK:
                    effects.add(SGR.BLINK);
                    break;
                case INVERSE:
                    effects.add(SGR.REVERSE);
                    break;
                default:
                    // Terminals have no common dim effect
                    break;
            }
        }
        return effects;
    }

    static boolean trueColor(String colorTerm) {
        return colorTerm != null && (colorTerm.equalsIgnoreCase("truecolor") || colorTerm.equalsIgnoreCase("24bit"));
    }
}
