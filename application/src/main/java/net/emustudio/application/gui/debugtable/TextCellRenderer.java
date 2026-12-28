/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.Constants;
import net.emustudio.application.debugging.Evaluation;

import javax.swing.*;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.util.Objects;

import static net.emustudio.application.Constants.FONT_MONOSPACED;

class TextCellRenderer extends JLabel implements TableCellRenderer {
    private static final Font FONT_ERROR = FONT_MONOSPACED.deriveFont(Font.ITALIC);

    private final DebugTableModel model;

    TextCellRenderer(DebugTableModel model) {
        this.model = Objects.requireNonNull(model);
        setFont(FONT_MONOSPACED);
        setDoubleBuffered(true);
        setOpaque(true);
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value,
                                                   boolean isSelected, boolean hasFocus, int row, int column) {
        boolean error = (value instanceof Evaluation) && ((Evaluation) value).isError();
        if (model.isRowAtCurrentInstruction(row)) {
            setBackground(Constants.DEBUGTABLE_COLOR_CURRENT_INSTRUCTION);
            setForeground(Color.WHITE);
        } else {
            setBackground((row % 2 == 0) ? Constants.DEBUGTABLE_COLOR_ROW_ODD : Constants.DEBUGTABLE_COLOR_ROW_EVEN);
            setForeground(error ? Constants.ERROR_COLOR : Color.BLACK);
        }
        setFont(error ? FONT_ERROR : FONT_MONOSPACED);
        if (value != null) {
            setText(value.toString());
        } else {
            setText("");
        }
        return this;
    }
}
