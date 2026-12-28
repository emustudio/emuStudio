/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.ui.swing.SwingIcons;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.util.Objects;

class BooleanCellRenderer extends DefaultTableCellRenderer {
    static final Icon BREAKPOINT_ICON = SwingIcons.load(GuiUtils.icon("breakpoint.svg"), 16);

    private final DebugTable table;

    BooleanCellRenderer(DebugTable table) {
        this.table = Objects.requireNonNull(table);
        setHorizontalAlignment(SwingConstants.CENTER);
    }

    @Override
    public Component getTableCellRendererComponent(JTable ignored, Object value, boolean isSelected,
                                                   boolean hasFocus, int row, int column) {
        super.getTableCellRendererComponent(table, null, false, hasFocus && value != null, row, column);
        setBackground(table.getRowBackground(row));
        setIcon(Boolean.TRUE.equals(value) ? BREAKPOINT_ICON : null);
        return this;
    }
}
