/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.brainduck.gui;

import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import java.awt.*;
import java.util.Enumeration;

import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED;

public class ColumnsRepainter {

    public void setMainColumn(int column, JTable table) {
        TableColumn tableColumn = table.getColumnModel().getColumn(table.convertColumnIndexToModel(column));
        if (tableColumn != null) {
            tableColumn.setHeaderRenderer(new MainRenderer(false));
            tableColumn.setCellRenderer(new MainRenderer(true));
        }
    }

    public void repaint(JTable table) {
        TableModel tableModel = table.getModel();
        Enumeration<TableColumn> columns = table.getColumnModel().getColumns();
        while (columns.hasMoreElements()) {
            TableColumn column = columns.nextElement();
            column.setHeaderValue(tableModel.getColumnName(column.getModelIndex()));
        }
        JTableHeader header = table.getTableHeader();
        header.revalidate();
        header.repaint();
    }

    private static class UBorder extends AbstractBorder {
        private static final int THICKNESS = 3;
        private static final Stroke STROKE = new BasicStroke(THICKNESS);
        private final boolean upper;

        public UBorder(boolean upper) {
            this.upper = upper;
        }

        @Override
        public Insets getBorderInsets(Component c, Insets insets) {
            insets.set(THICKNESS, THICKNESS, THICKNESS, THICKNESS);
            return insets;
        }

        @Override
        public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
            if (!(g instanceof Graphics2D)) return;

            Graphics2D g2d = (Graphics2D) g.create();
            try {
                g2d.setColor(c.getForeground());
                g2d.setStroke(STROKE);
                g2d.drawLine(x, y + height, x, y);
                g2d.drawLine(x + width, y, x + width, y + height);

                if (!upper) {
                    g2d.drawLine(x, y, x + width, y);
                    g2d.drawLine(x + width - 1, y, x + width - 1, y + height);
                }
                g2d.drawLine(x, y + height, x + width, y + height);
            } finally {
                g2d.dispose();
            }
        }

    }

    private static class MainRenderer extends JLabel implements TableCellRenderer {

        private MainRenderer(boolean upper) {
            setFont(FONT_MONOSPACED);
            setBorder(new UBorder(upper));
            setHorizontalAlignment(CENTER);
        }

        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int rowIndex, int vColIndex) {
            setForeground(rowIndex < 0 ? table.getTableHeader().getForeground() : table.getForeground());
            setText(value.toString());
            setToolTipText((String) value);
            return this;
        }

    }

}
