/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import javax.swing.*;
import java.awt.FontMetrics;
import java.awt.Insets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Draws a label with its text shortened in the middle, so that the user sees the beginning and the end of a file name.
 * <p>
 * The label overrides {@link JLabel#getText()} by {@link #text(String)}, and {@link JComponent#paintComponent} by
 * {@link #paint(JLabel, Runnable)}. The text of the label stays whole, so its preferred size does, too.
 */
final class Shortener {
    private static final String DOTS = "...";
    private static final Pattern CHARACTER = Pattern.compile("\\X");

    private String painted;

    /**
     * @param text whole text of the label
     * @return shortened text while the label is painted, otherwise the whole one
     */
    String text(String text) {
        return (painted != null) ? painted : text;
    }

    /**
     * @param label label
     * @param paint paints the label
     */
    void paint(JLabel label, Runnable paint) {
        String text = label.getText();
        if (text != null && !text.startsWith("<html>")) {
            painted = shortenToFit(text, label.getFontMetrics(label.getFont()), availableWidth(label));
        }
        try {
            paint.run();
        } finally {
            painted = null;
        }
    }

    private static int availableWidth(JLabel label) {
        Insets insets = label.getInsets();
        int icon = (label.getIcon() == null) ? 0 : label.getIcon().getIconWidth() + label.getIconTextGap();
        return label.getWidth() - insets.left - insets.right - icon;
    }

    /**
     * Shortens a text to fit the given width. It is cut in the middle, and dots are put there. Unicode characters which the
     * user sees as one stay whole.
     *
     * @param text    text
     * @param metrics metrics of the font
     * @param width   available width in pixels
     * @return the text if it fits; otherwise a shorter one. If not even the dots fit, only some of them, or nothing.
     */
    static String shortenToFit(String text, FontMetrics metrics, int width) {
        if (metrics.stringWidth(text) <= width) {
            return text;
        }
        String best = "";
        int low = 0;
        int high = text.length() - 1;
        while (low <= high) {
            int length = low + (high - low) / 2;
            String candidate = shorten(text, length);
            if (metrics.stringWidth(candidate) <= width) {
                best = candidate;
                low = length + 1;
            } else {
                high = length - 1;
            }
        }
        return best;
    }

    private static String shorten(String text, int maxLength) {
        if (maxLength < DOTS.length()) {
            return DOTS.substring(0, maxLength);
        }
        int visible = maxLength - DOTS.length();
        int prefixBudget = visible / 2;
        int suffixBoundary = text.length() - (visible - prefixBudget);
        int prefixEnd = 0;
        int suffixStart = text.length();
        Matcher characters = CHARACTER.matcher(text);
        while (characters.find()) {
            if (characters.end() <= prefixBudget && isSafeToShortenAt(text, characters.end())) {
                prefixEnd = characters.end();
            }
            if (characters.start() >= suffixBoundary && isSafeToShortenAt(text, characters.start())) {
                suffixStart = characters.start();
                break;
            }
        }
        return text.substring(0, prefixEnd) + DOTS + text.substring(suffixStart);
    }

    private static boolean isSafeToShortenAt(String text, int index) {
        if (index == 0 || index == text.length()) {
            return true;
        }
        // The pattern can split an emoji after a joiner or before a skin tone modifier
        int next = text.codePointAt(index);
        return text.charAt(index - 1) != '\u200D' && (next < 0x1F3FB || next > 0x1F3FF);
    }
}
