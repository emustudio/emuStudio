/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem.gui.table;

import javax.swing.*;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.util.Objects;

import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED;

class MemoryCellRenderer extends JLabel implements TableCellRenderer {
    private final static Font FONT_MONOSPACED_BOLD = FONT_MONOSPACED.deriveFont(Font.BOLD);

    MemoryCellRenderer(JTableHeader header, MemoryTableModel tableModel, JScrollPane paneMemory, int rowHeight) {
        setOpaque(true);
        setDoubleBuffered(true);
        setBorder(BorderFactory.createEmptyBorder());
        setFont(FONT_MONOSPACED);
        setHorizontalAlignment(CENTER);

        String[] rowNames = new String[tableModel.getColumnCount()];
        for (int i = 0; i < rowNames.length; i++) {
            rowNames[i] = String.format("%02X / %02d", i, i);
        }

        JList<String> rowHeader = new JList<>(rowNames);

        FontMetrics fm = rowHeader.getFontMetrics(rowHeader.getFont());
        int char_width = 17;
        if (fm != null) {
            char_width = fm.stringWidth("FF");
        }

        rowHeader.setFixedCellWidth(char_width * 4);
        rowHeader.setFixedCellHeight(rowHeight);
        rowHeader.setCellRenderer(new MemoryRowHeaderRenderer(header));

        paneMemory.setRowHeaderView(rowHeader);
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
        boolean line = MemoryTableModel.isBitLine(column);
        setFont(line || MemoryTableModel.isBitInstruction(column) ? FONT_MONOSPACED_BOLD : FONT_MONOSPACED);
        if (isSelected) {
            setBackground(table.getSelectionBackground());
            setForeground(table.getSelectionForeground());
        } else {
            Color background = table.getBackground();
            if (line) {
                background = Objects.requireNonNullElse(UIManager.getColor("emuStudio.ssemLineBackground"), background);
            } else if (row % 2 != 0) {
                background = Objects.requireNonNullElse(UIManager.getColor("emuStudio.ssemAlternateRowBackground"), background);
            }
            setBackground(background);
            setForeground(table.getForeground());
        }
        setText(value.toString());
        return this;
    }
}
