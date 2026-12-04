/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui.table;

import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.plugins.memory.bytemem.gui.AnnotationLabels;

import javax.swing.*;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.util.Objects;

import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED;
import static net.emustudio.plugins.memory.bytemem.gui.Constants.BANK_COLOR;
import static net.emustudio.plugins.memory.bytemem.gui.Constants.ROM_COLOR;

class MemoryCellRenderer extends JLabel implements TableCellRenderer {
    private static final Color INSTRUCTION_COLOR = new Color(0xffcccc);
    private static final Color LABEL_COLOR = new Color(0xe6e6e6);
    private static final Color DARK_INSTRUCTION_COLOR = new Color(0x5c3c42);
    private static final Color DARK_LABEL_COLOR = new Color(0x4e5156);
    private static final Color DARK_ROM_COLOR = new Color(0x6b3931);
    private static final Color DARK_BANK_COLOR = new Color(0x55472f);

    private final MemoryTableModel tableModel;
    private final MemoryAnnotations annotations;
    private final CPUContext executionState;
    private final JList<String> rowHeader;
    private final String[] addresses;
    private int currentPage;

    MemoryCellRenderer(JTableHeader header, MemoryTableModel tableModel, JScrollPane paneMemory, int rowHeight,
                       MemoryAnnotations annotations, CPUContext executionState) {
        this.tableModel = Objects.requireNonNull(tableModel);
        this.annotations = annotations;
        this.executionState = executionState;

        setOpaque(true);
        setDoubleBuffered(true);
        setBorder(BorderFactory.createEmptyBorder());
        setFont(FONT_MONOSPACED);
        setHorizontalAlignment(CENTER);

        currentPage = tableModel.getPage();
        addresses = new String[tableModel.getRowCount()];
        for (int i = 0; i < addresses.length; i++) {
            addresses[i] = Numbers.formatHex(tableModel.getColumnCount() * i
                    + tableModel.getColumnCount() * tableModel.getRowCount() * currentPage, 4);
        }
        rowHeader = new JList<>(addresses);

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
    public Component getTableCellRendererComponent(JTable table, Object value,
                                                   boolean isSelected, boolean hasFocus, int row, int column) {
        int address = tableModel.toAddress(row, column);
        boolean mapped = tableModel.isMappedAddress(address);
        String label = mapped ? AnnotationLabels.at(annotations, address) : "";
        boolean current = mapped && executionState != null && executionState.getInstructionLocation() == address;
        StringBuilder tooltip = new StringBuilder("<html>");
        if (current) tooltip.append("Current instruction<br>");
        if (!label.isEmpty()) tooltip.append("Label: ").append(escape(label)).append("<br>");
        if (tableModel.isROMAt(row, column)) tooltip.append("Read-only memory<br>");
        if (tableModel.isAtBANK(row, column)) tooltip.append("Banked memory<br>");
        setToolTipText(tooltip.length() == 6 ? null : tooltip.append("</html>").toString());
        if (isSelected) {
            setBackground(table.getSelectionBackground());
            setForeground(table.getSelectionForeground());
        } else {
            boolean dark = UIManager.getBoolean("laf.dark");
            if (current) {
                setBackground(dark ? DARK_INSTRUCTION_COLOR : INSTRUCTION_COLOR);
            } else if (!label.isEmpty()) {
                setBackground(dark ? DARK_LABEL_COLOR : LABEL_COLOR);
            } else if (tableModel.isROMAt(row, column)) {
                setBackground(dark ? DARK_ROM_COLOR : ROM_COLOR);
            } else if (tableModel.isAtBANK(row, column)) {
                setBackground(dark ? DARK_BANK_COLOR : BANK_COLOR);
            } else {
                setBackground(table.getBackground());
            }
            setForeground(table.getForeground());
        }
        remakeAddresses();
        setText(value.toString());
        return this;
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\n", "<br>");
    }

    private void remakeAddresses() {
        if (currentPage == tableModel.getPage()) {
            return;
        }
        currentPage = tableModel.getPage();
        for (int i = 0; i < addresses.length; i++) {
            addresses[i] = String.format("%1$04Xh",
                    tableModel.getColumnCount() * i + tableModel.getColumnCount()
                            * tableModel.getRowCount() * currentPage);
        }
        rowHeader.setListData(addresses);
    }
}
