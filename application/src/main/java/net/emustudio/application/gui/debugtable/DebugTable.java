/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import javax.swing.*;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.util.Objects;

public class DebugTable extends JTable {
    private static final int BREAKPOINT_WIDTH = 24;

    private final DebugTableModel tableModel;

    public DebugTable(DebugTableModel tableModel) {
        super(Objects.requireNonNull(tableModel));
        this.tableModel = tableModel;

        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setIntercellSpacing(new Dimension(0, 0));
        setShowGrid(false);
        setFillsViewportHeight(true);
        setOpaque(true);

        setDefaultRenderer(Object.class, new TextCellRenderer(tableModel));
        setDefaultRenderer(Boolean.class, new BooleanCellRenderer());
        for (int i = 0; i < tableModel.getColumnCount(); i++) {
            if (tableModel.getColumnClass(i) == Boolean.class) {
                TableColumn column = getColumnModel().getColumn(i);
                column.setCellEditor(new BooleanCellEditor());
                column.setMinWidth(BREAKPOINT_WIDTH);
                column.setMaxWidth(BREAKPOINT_WIDTH);
            }
        }

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                tableModel.setMaxRows(getVisibleRect().height / getRowHeight());
            }
        });
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int row = rowAtPoint(event.getPoint());
        int column = columnAtPoint(event.getPoint());
        if (row < 0 || column < 0) {
            return null;
        }
        return tableModel.getToolTipAt(row, convertColumnIndexToModel(column));
    }
}
