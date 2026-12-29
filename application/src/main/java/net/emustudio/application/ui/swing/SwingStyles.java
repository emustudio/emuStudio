/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.Palette;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import java.awt.*;
import java.util.Set;

/**
 * Look of {@link Style styles}.
 */
final class SwingStyles {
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
            font = GuiUtils.monospaced(font.getStyle(), font.getSize());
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
        Palette palette = Palette.current();
        if (styles.contains(Style.ERROR)) {
            return palette.error;
        }
        if (styles.contains(Style.WARNING)) {
            return palette.warning;
        }
        if (styles.contains(Style.HIGHLIGHT)) {
            return palette.highlight;
        }
        if (styles.contains(Style.MUTED)) {
            return palette.hint;
        }
        return base;
    }

    /**
     * Applies styles to a component, starting from its look without styles. A change of the look and feel replaces the
     * styles with a new look without styles.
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
                component.setFont(new FontUIResource(font));
            }
        }
        if (baseColor != null) {
            Color color = foreground(baseColor, styles);
            if (!color.equals(component.getForeground())) {
                component.setForeground(new ColorUIResource(color));
            }
        }
    }
}
