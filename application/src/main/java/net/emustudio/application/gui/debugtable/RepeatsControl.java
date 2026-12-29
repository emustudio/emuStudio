/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import com.formdev.flatlaf.util.UIScale;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Locale;
import java.util.Objects;
import java.util.function.IntPredicate;

/**
 * Expands and collapses repeated instructions in the debugger table: by a click on the marker beside the address, or by the
 * right and left arrow in the selected row.
 */
final class RepeatsControl extends MouseAdapter {
    private static final int MARKER_WIDTH = 20;

    private final DebugTable table;
    private final DebugTableModel model;
    private boolean overMarker;

    RepeatsControl(DebugTable table, DebugTableModel model) {
        this.table = Objects.requireNonNull(table);
        this.model = Objects.requireNonNull(model);
    }

    void install() {
        table.addMouseListener(this);
        table.addMouseMotionListener(this);
        bind("RIGHT", model::isFolded);
        bind("LEFT", model::isInExpanded);
    }

    /**
     * @return description of repeated instructions in the row, or null if there are none
     */
    static String describe(DebugTableModel model, int row) {
        if (model.isFolded(row)) {
            return String.format(Locale.ROOT, "%,d identical instructions from %s. Click on the arrow or press Right to "
                    + "expand them.", model.getRepeats(row), model.formatAddress(model.getLocationAt(row)));
        }
        return model.isExpanded(row)
                ? "Repeated instructions. Click on the arrow or press Left to collapse them." : null;
    }

    private void bind(String key, IntPredicate condition) {
        InputMap keys = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        Object otherwise = keys.get(KeyStroke.getKeyStroke(key)); // moves to another column
        keys.put(KeyStroke.getKeyStroke(key), "repeats" + key);
        table.getActionMap().put("repeats" + key, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                for (int row = 0; table.isEnabled() && row < table.getRowCount(); row++) {
                    if (model.isShownAt(row, table.getSelectedLocation()) && condition.test(row)) {
                        model.toggleRepeats(row);
                        return;
                    }
                }
                Action action = otherwise == null ? null : table.getActionMap().get(otherwise);
                if (action != null) {
                    action.actionPerformed(e);
                }
            }
        });
    }

    @Override
    public void mouseClicked(MouseEvent e) {
        int row = findMarker(e.getPoint());
        if (row >= 0 && SwingUtilities.isLeftMouseButton(e)) {
            model.toggleRepeats(row);
            e.consume();
        }
    }

    @Override
    public void mouseMoved(MouseEvent e) {
        updateCursor(findMarker(e.getPoint()) >= 0);
    }

    @Override
    public void mouseExited(MouseEvent e) {
        updateCursor(false);
    }

    private void updateCursor(boolean over) {
        if (over) {
            table.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        } else if (overMarker) {
            table.setCursor(null);
        }
        overMarker = over;
    }

    /**
     * @return row with the marker of repeated instructions at the point, or -1
     */
    private int findMarker(Point point) {
        int row = table.rowAtPoint(point);
        int column = table.columnAtPoint(point);
        if (!table.isEnabled() || row < 0 || column < 0
                || table.convertColumnIndexToModel(column) != model.getMarkerColumn()
                || point.x >= table.getCellRect(row, column, true).x + UIScale.scale(MARKER_WIDTH)) {
            return -1;
        }
        return model.isFolded(row) || model.isExpanded(row) ? row : -1;
    }
}
