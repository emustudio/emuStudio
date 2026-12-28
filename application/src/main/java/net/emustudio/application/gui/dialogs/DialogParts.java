/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.ui.swing.SwingIcons;
import net.emustudio.emulib.plugin.PluginDescriptor;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;

/**
 * Swing components which dialogs with a schema have in common.
 */
final class DialogParts {

    private DialogParts() {
    }

    static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() + 2));
        return label;
    }

    /**
     * @return text which wraps to the width of its parent
     */
    static JTextArea wrappedText(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(UIManager.getFont("Label.font"));
        return area;
    }

    static JScrollPane borderlessScroll(JComponent content, int unitIncrement) {
        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getHorizontalScrollBar().setUnitIncrement(unitIncrement);
        scroll.getVerticalScrollBar().setUnitIncrement(unitIncrement);
        return scroll;
    }

    /**
     * @param orientation constant from {@link SwingConstants}
     */
    static JToolBar toolbar(int orientation) {
        JToolBar toolbar = new JToolBar(orientation);
        toolbar.setFloatable(false);
        toolbar.setOpaque(false);
        toolbar.setBorder(BorderFactory.createEmptyBorder());
        return toolbar;
    }

    /**
     * @param icon name of the picture without extension
     * @param text what the button does
     */
    static JButton iconButton(String icon, String text) {
        return describe(new JButton(), icon, text);
    }

    /**
     * @param icon name of the picture without extension
     * @param text what the button turns on
     */
    static JToggleButton iconToggle(String icon, String text) {
        return describe(new JToggleButton(), icon, text);
    }

    private static <T extends AbstractButton> T describe(T button, String icon, String text) {
        button.setIcon(SwingIcons.load(GuiUtils.icon(icon + ".svg")));
        button.setToolTipText(text);
        button.getAccessibleContext().setAccessibleName(text);
        return button;
    }

    static Color separatorColor() {
        return UIManager.getColor("Separator.foreground");
    }

    static String nameOf(PluginDescriptor.Category category) {
        String name = category.name();
        return category == PluginDescriptor.Category.CPU
                ? name : name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    static String nameOf(PluginDescriptor.Type type) {
        switch (type) {
            case COMPILER:
                return "Compiler";
            case CPU:
                return "CPU";
            case MEMORY:
                return "Memory";
            default:
                return "Device";
        }
    }
}
