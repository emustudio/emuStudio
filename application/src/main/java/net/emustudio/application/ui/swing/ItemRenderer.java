/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import javax.swing.*;
import java.awt.Graphics;

/**
 * Draws items of lists and combo boxes. Long texts are shortened.
 */
class ItemRenderer extends DefaultListCellRenderer {
    private final Shortener shortener = new Shortener();

    @Override
    public String getText() {
        return (shortener == null) ? super.getText() : shortener.text(super.getText()); // null in the super constructor
    }

    @Override
    protected void paintComponent(Graphics g) {
        shortener.paint(this, () -> super.paintComponent(g));
    }
}
