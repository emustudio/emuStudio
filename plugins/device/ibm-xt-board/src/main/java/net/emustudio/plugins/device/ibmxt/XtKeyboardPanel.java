/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.ui.GUI;

import javax.swing.AbstractButton;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/** US 83-key layout, in half-key columns (IBM 5160 Technical Reference, page 1-68). */
final class XtKeyboardPanel {
    private final GUI gui;
    private final XtKeyboardInput input;
    private final JPanel panel;
    private final List<JToggleButton> modifiers = new ArrayList<>();

    XtKeyboardPanel(GUI gui, XtKeyboardInput input) {
        this.gui = gui;
        this.input = input;
        panel = gui.panel("insets 6, gap 2, alignx center", "[18!,fill]".repeat(42), "[34!,fill]".repeat(5));

        for (int row = 0; row < 5; row++) {
            int function = row * 2 + 1;
            addRow(0x3a + function, 0, row, "F" + function, "F" + (function + 1));
        }

        addRow(0x01, 5, 0, "Esc", "1 !", "2 @", "3 #", "4 $", "5 %", "6 ^", "7 &", "8 *", "9 (", "0 )", "- _", "= +");
        addKey("⌫", 0x0e, 31, 0, 3, 1);
        addKey("Tab", 0x0f, 5, 1, 3, 1);
        addRow(0x10, 8, 1, "Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P", "[ {", "] }");
        addKey("↵", 0x1c, 32, 1, 2, 2);
        addModifier("Ctrl", 0x1d, 5, 2, 3);
        addRow(0x1e, 8, 2, "A", "S", "D", "F", "G", "H", "J", "K", "L", "; :", "' \"", "` ~");
        addModifier("⇧", 0x2a, 5, 3, 2);
        addRow(0x2b, 7, 3, "\\ |", "Z", "X", "C", "V", "B", "N", "M", ", <", ". >", "/ ?");
        addModifier("Shift", 0x36, 29, 3, 3);
        addKey(legends("*", "PrtSc"), 0x37, 32, 3, 2, 1);
        addModifier("Alt", 0x38, 5, 4, 4);
        addKey("Space", 0x39, 9, 4, 21, 1);
        addKey("Caps Lock", 0x3a, 30, 4, 4, 1);

        addKey("Num Lock", 0x45, 34, 0, 4, 1);
        addKey("Scroll Lock", 0x46, 38, 0, 4, 1);
        addRow(0x47, 34, 1, legends("7", "Home"), legends("8", "↑"), legends("9", "PgUp"), "−");
        addRow(0x4b, 34, 2, legends("4", "←"), "5", legends("6", "→"));
        addKey("+", 0x4e, 40, 2, 2, 3);
        addRow(0x4f, 34, 3, legends("1", "End"), legends("2", "↓"), legends("3", "PgDn"));
        addKey(legends("0", "Ins"), 0x52, 34, 4, 3, 1);
        addKey(legends(".", "Del"), 0x53, 37, 4, 3, 1);
    }

    JPanel component() {
        return panel;
    }

    void clearModifiers() {
        modifiers.forEach(button -> button.setSelected(false));
    }

    private void addRow(int firstScan, int column, int row, String... labels) {
        for (int i = 0; i < labels.length; i++) {
            addKey(labels[i], firstScan + i, column + i * 2, row, 2, 1);
        }
    }

    private void addKey(String label, int scan, int column, int row, int width, int height) {
        AbstractButton button = gui.button(label);
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) input.setMouseKey(scan, true);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) input.setMouseKey(scan, false);
            }
        });
        addButton(button, column, row, width, height);
    }

    private void addModifier(String label, int scan, int column, int row, int width) {
        JToggleButton button = new JToggleButton(label);
        button.addActionListener(event -> input.setMouseKey(scan, button.isSelected()));
        modifiers.add(button);
        addButton(button, column, row, width, 1);
    }

    private void addButton(AbstractButton button, int column, int row, int width, int height) {
        button.setFocusable(false);
        button.setMargin(new Insets(0, 0, 0, 0));
        panel.add(button, "cell " + column + " " + row + " " + width + " " + height + ", grow");
    }

    private static String legends(String top, String bottom) {
        return "<html><center>" + top + "<br>" + bottom;
    }
}
