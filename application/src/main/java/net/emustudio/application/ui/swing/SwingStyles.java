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
package net.emustudio.application.ui.swing;

import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import java.awt.*;
import java.util.Set;

import static net.emustudio.application.Constants.ERROR_COLOR;
import static net.emustudio.application.Constants.HINT_COLOR;

/**
 * Look of {@link Style styles}.
 */
final class SwingStyles {
    static final Color HIGHLIGHT_COLOR = new Color(0x0B57D0);
    static final Color HIGHLIGHT_BACKGROUND = new Color(0xFFF2B3);

    private SwingStyles() {
    }

    /**
     * Returns the font of styled text.
     *
     * @param base   font without styles
     * @param styles styles
     * @return font
     */
    static Font font(Font base, Set<Style> styles) {
        Font font = base;
        if (styles.contains(Style.MONOSPACE)) {
            font = new Font(Font.MONOSPACED, font.getStyle(), font.getSize());
        }
        if (styles.contains(Style.BOLD) || styles.contains(Style.HIGHLIGHT)) {
            font = font.deriveFont(font.getStyle() | Font.BOLD);
        }
        return font;
    }

    /**
     * Returns the color of styled text.
     *
     * @param base   color without styles
     * @param styles styles
     * @return color
     */
    static Color foreground(Color base, Set<Style> styles) {
        if (styles.contains(Style.ERROR)) {
            return ERROR_COLOR;
        }
        if (styles.contains(Style.HIGHLIGHT)) {
            return HIGHLIGHT_COLOR;
        }
        if (styles.contains(Style.MUTED)) {
            return HINT_COLOR;
        }
        return base;
    }

    /**
     * Applies styles to a component, starting from its look without styles.
     *
     * @param component  component
     * @param baseFont   font without styles; null if the component draws without a font of its own
     * @param baseColor  color without styles; null if the component has no color of its own
     * @param styles     styles
     */
    static void apply(JComponent component, Font baseFont, Color baseColor, Set<Style> styles) {
        if (baseFont != null) {
            Font font = font(baseFont, styles);
            if (!font.equals(component.getFont())) {
                component.setFont(font);
            }
        }
        if (baseColor != null) {
            Color color = foreground(baseColor, styles);
            if (!color.equals(component.getForeground())) {
                component.setForeground(color);
            }
        }
    }
}
