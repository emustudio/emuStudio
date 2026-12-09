/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;

import static net.emustudio.application.gui.framework.EmuStudioGui.loadIcon;

class BooleanCellRenderer extends DefaultTableCellRenderer {
    private static final Icon BOOLEAN_ICON = loadIcon("/net/emustudio/application/gui/icons/breakpoint.png");

    public BooleanCellRenderer() {
        setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                   boolean hasFocus, int row, int column) {

        super.getTableCellRendererComponent(table, null, isSelected, hasFocus, row, column);
        setIcon((value != null && (Boolean) value) ? BOOLEAN_ICON : null);
        return this;
    }
}
