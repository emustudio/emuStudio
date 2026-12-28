/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import javax.swing.*;
import javax.swing.table.TableCellEditor;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.EventObject;

class BooleanCellEditor extends AbstractCellEditor implements TableCellEditor, MouseListener {
    private final JLabel component = new JLabel("", SwingConstants.CENTER);
    private boolean value;
    private boolean isMouseEvent;

    BooleanCellEditor() {
        component.addMouseListener(this);
        InputMap im = component.getInputMap(JComponent.WHEN_FOCUSED);
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "click");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "click");
        component.getActionMap().put("click", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setValue(!value);
            }
        });
    }

    private void setValue(boolean value) {
        this.value = value;
        component.setIcon(value ? BooleanCellRenderer.BREAKPOINT_ICON : null);
    }

    @Override
    public boolean isCellEditable(EventObject e) {
        isMouseEvent = e instanceof MouseEvent;
        return true;
    }

    @Override
    public Object getCellEditorValue() {
        return value;
    }

    @Override
    public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
        setValue(isMouseEvent != (boolean) value);
        component.setOpaque(true);
        component.setBackground(((DebugTable) table).getRowBackground(row));
        return component;
    }

    @Override
    public void mouseClicked(MouseEvent e) {
        fireEditingStopped();
    }

    @Override
    public void mousePressed(MouseEvent e) {
        fireEditingStopped();
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        fireEditingStopped();
    }

    @Override
    public void mouseEntered(MouseEvent e) {
        fireEditingStopped();
    }

    @Override
    public void mouseExited(MouseEvent e) {
        fireEditingStopped();
    }
}
