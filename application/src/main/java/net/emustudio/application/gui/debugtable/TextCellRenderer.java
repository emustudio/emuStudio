/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.Palette;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.gui.GuiUtils;

import javax.swing.*;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.geom.Path2D;
import java.util.Locale;
import java.util.Objects;

/**
 * Text of a cell. A triangle marks the current instruction, another one repeated instructions, and instructions with a breakpoint are bold.
 */
class TextCellRenderer extends JLabel implements TableCellRenderer {
    private static final String HEX_PREFIX = "0x";

    private final DebugTable table;
    private final DebugTableModel model;
    private final int markerColumn;

    TextCellRenderer(DebugTable table, DebugTableModel model) {
        this.table = Objects.requireNonNull(table);
        this.model = Objects.requireNonNull(model);
        this.markerColumn = model.getMarkerColumn();
        setOpaque(true);
        putClientProperty("html.disable", true); // comments are shown as they are written
        setBorder(BorderFactory.createEmptyBorder(0, UIScale.scale(5), 0, UIScale.scale(5)));
        setIconTextGap(UIScale.scale(4));
    }

    @Override
    public Component getTableCellRendererComponent(JTable ignored, Object value,
                                                   boolean isSelected, boolean hasFocus, int row, int column) {
        boolean error = (value instanceof Evaluation) && ((Evaluation) value).isError();
        int style = (error ? Font.ITALIC : Font.PLAIN) | (model.hasBreakpoint(row) ? Font.BOLD : Font.PLAIN);
        setFont(GuiUtils.monospaced(style, table.getFont().getSize()));
        setBackground(table.getRowBackground(row));
        setForeground(error ? Palette.current().error : table.getForeground());

        int modelColumn = table.convertColumnIndexToModel(column);
        boolean marked = modelColumn == markerColumn;
        String text = Objects.toString(value, "");
        // Addresses fill the whole column, so the prefix would only repeat in every row
        if (marked && text.startsWith(HEX_PREFIX)) {
            text = text.substring(HEX_PREFIX.length());
        }
        if (!error && model.isFolded(row) && model.isInstructionText(modelColumn)) {
            text += String.format(Locale.ROOT, "  \u00d7 %,d", model.getRepeats(row));
        }
        setText(text);
        setIcon(marked ? findMarker(row) : null);
        return this;
    }

    private Icon findMarker(int row) {
        if (model.isRowAtCurrentInstruction(row)) {
            return Marker.CURRENT;
        }
        return model.isFolded(row) ? Marker.FOLDED : model.isExpanded(row) ? Marker.EXPANDED : Marker.NONE;
    }

    private enum Marker implements Icon {
        NONE, CURRENT, FOLDED, EXPANDED;

        @Override
        public void paintIcon(Component c, Graphics graphics, int x, int y) {
            if (this == NONE) {
                return;
            }
            float unit = UIScale.scale(1f);
            Path2D shape = new Path2D.Float();
            Graphics2D g = (Graphics2D) graphics.create();
            g.translate(x, y);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(c.getForeground());
            if (this == CURRENT) {
                shape.moveTo(unit, unit);
                shape.lineTo(11 * unit, 7 * unit);
                shape.lineTo(unit, 13 * unit);
                shape.closePath();
                g.fill(shape);
            } else {
                // an open arrow, so it differs from the current instruction
                shape.moveTo(4 * unit, 3 * unit);
                shape.lineTo(8 * unit, 7 * unit);
                shape.lineTo(4 * unit, 11 * unit);
                if (this == EXPANDED) {
                    g.rotate(Math.PI / 2, 6 * unit, 7 * unit);
                }
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g.setStroke(new BasicStroke(1.5f * unit, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(shape);
            }
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return UIScale.scale(12);
        }

        @Override
        public int getIconHeight() {
            return UIScale.scale(14);
        }
    }
}
