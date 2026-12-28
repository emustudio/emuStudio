/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.Constants;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;

class BooleanCellRenderer extends DefaultTableCellRenderer {
    static final Icon BREAKPOINT_ICON = new ImageIcon(
            BooleanCellRenderer.class.getResource("/net/emustudio/application/gui/dialogs/breakpoint.png")
    );

    BooleanCellRenderer() {
        setHorizontalAlignment(SwingConstants.CENTER);
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                   boolean hasFocus, int row, int column) {
        setBackground(rowColor(row));
        super.getTableCellRendererComponent(table, null, isSelected, hasFocus, row, column);
        setIcon(Boolean.TRUE.equals(value) ? BREAKPOINT_ICON : null);
        return this;
    }

    static Color rowColor(int row) {
        return (row % 2 == 0) ? Constants.DEBUGTABLE_COLOR_ROW_ODD : Constants.DEBUGTABLE_COLOR_ROW_EVEN;
    }
}
