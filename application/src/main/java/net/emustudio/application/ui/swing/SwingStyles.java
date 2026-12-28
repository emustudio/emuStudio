/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
    static final Color WARNING_COLOR = new Color(0x9A5B00);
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
        if (styles.contains(Style.WARNING)) {
            return WARNING_COLOR;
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
