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

import net.emustudio.emulib.ui.Key;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.net.URL;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small helpers of views.
 */
final class Parts {
    private static final String SHORTCUT = "emustudio.shortcut";
    private static final Map<URL, ImageIcon> ICONS = new ConcurrentHashMap<>();

    private Parts() {
    }

    /**
     * Returns a text for a Swing label or tooltip, which shows more lines and never interprets HTML of the plugin.
     *
     * @param text text from a plugin
     * @return text for Swing
     */
    static String text(String text) {
        if (!text.contains("\n") && !text.regionMatches(true, 0, "<html>", 0, 6)) {
            return text;
        }
        StringBuilder html = new StringBuilder("<html>");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '<':
                    html.append("&lt;");
                    break;
                case '>':
                    html.append("&gt;");
                    break;
                case '&':
                    html.append("&amp;");
                    break;
                case '\n':
                    html.append("<br>");
                    break;
                default:
                    html.append(c);
            }
        }
        return html.append("</html>").toString();
    }

    /**
     * Loads an icon.
     *
     * @param url PNG image; can be null
     * @return icon; null if the URL is null
     */
    static ImageIcon icon(URL url) {
        return (url == null) ? null : ICONS.computeIfAbsent(url, ImageIcon::new);
    }

    /**
     * Lets a key press a button while its window is focused.
     *
     * @param button button
     * @param old    key used so far; can be null
     * @param key    new key; can be null
     */
    static void shortcut(AbstractButton button, Key old, Key key) {
        if (Objects.equals(old, key)) {
            return;
        }
        InputMap keys = button.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        if (old != null) {
            SwingKeys.toKeyStroke(old).ifPresent(keys::remove);
        }
        if (key != null) {
            SwingKeys.toKeyStroke(key).ifPresent(stroke -> keys.put(stroke, SHORTCUT));
            button.getActionMap().put(SHORTCUT, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (button.isEnabled() && button.isShowing()) {
                        button.doClick(0);
                    }
                }
            });
        }
    }

    /**
     * Returns a tooltip which tells the shortcut.
     *
     * @param text     tooltip; can be empty
     * @param shortcut shortcut; can be null
     * @return tooltip
     */
    static String withShortcut(String text, Key shortcut) {
        if (shortcut == null) {
            return text;
        }
        return text.isEmpty() ? "(" + shortcut + ")" : text + " (" + shortcut + ")";
    }
}
