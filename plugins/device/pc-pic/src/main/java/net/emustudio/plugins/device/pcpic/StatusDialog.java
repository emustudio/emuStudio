/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.Component;
import java.awt.Font;
import java.util.Locale;

final class StatusDialog extends DialogBase {
    private static final String[] COLUMNS = {
            "Register", "Hex", "IRQ 7", "IRQ 6", "IRQ 5", "IRQ 4", "IRQ 3", "IRQ 2", "IRQ 1", "IRQ 0"
    };

    private final GUI gui;
    private final Pic8259 controller;
    private final Timer refreshTimer = new Timer(100, event -> refresh());
    private final DefaultTableModel model = new DefaultTableModel(new Object[][]{
            {"Request (IRR)"}, {"Mask (IMR)"}, {"In service (ISR)"}
    }, COLUMNS) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private JLabel vectorBase;

    StatusDialog(JFrame parent, GUI gui, Pic8259 controller) {
        super(parent, "8259A PIC status", false);
        this.gui = gui;
        this.controller = controller;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JTable table = new JTable(model);
        gui.styleTable(table);
        table.setShowHorizontalLines(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getAccessibleContext().setAccessibleName("Interrupt registers");

        Font valueFont = new Font(Font.MONOSPACED, Font.PLAIN, table.getFont().getSize());
        Font setBitFont = valueFont.deriveFont(Font.BOLD);
        DefaultTableCellRenderer valueRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                super.getTableCellRendererComponent(source, value, selected, focused, row, column);
                setHorizontalAlignment(CENTER);
                setFont("1".equals(value) ? setBitFont : valueFont);
                return this;
            }
        };
        var columns = table.getColumnModel();
        var headerMetrics = table.getTableHeader().getFontMetrics(table.getTableHeader().getFont());
        columns.getColumn(0).setPreferredWidth(table.getFontMetrics(table.getFont()).stringWidth("In service (ISR)") + 16);
        for (int column = 1; column < COLUMNS.length; column++) {
            columns.getColumn(column).setPreferredWidth(headerMetrics.stringWidth(COLUMNS[column]) + 16);
            columns.getColumn(column).setCellRenderer(valueRenderer);
        }
        table.setPreferredScrollableViewportSize(table.getPreferredSize());

        vectorBase = gui.label("");
        vectorBase.setFont(valueFont);
        refresh();
        JPanel panel = gui.panel("insets dialog, fillx, wrap 2", "[][grow]", "");
        panel.add(gui.label("Vector base"));
        panel.add(vectorBase);
        panel.add(gui.scrollPane(table), "span, growx, gaptop 8, wrap");
        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(close);
        panel.add(close, "span, align right, gaptop 8");
        return panel;
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible) {
            refresh();
            refreshTimer.start();
        } else {
            refreshTimer.stop();
        }
        super.setVisible(visible);
    }

    @Override
    public void dispose() {
        refreshTimer.stop();
        super.dispose();
    }

    private void refresh() {
        var status = controller.snapshot();
        vectorBase.setText(hex(status.vectorBase));
        updateRegister(0, status.request);
        updateRegister(1, status.mask);
        updateRegister(2, status.inService);
    }

    private void updateRegister(int row, int value) {
        String hexValue = hex(value);
        if (hexValue.equals(model.getValueAt(row, 1))) {
            return;
        }
        model.setValueAt(hexValue, row, 1);
        for (int irq = 7; irq >= 0; irq--) {
            model.setValueAt((value & (1 << irq)) == 0 ? "0" : "1", row, COLUMNS.length - 1 - irq);
        }
    }

    private static String hex(int value) {
        return String.format(Locale.ROOT, "%02Xh", value);
    }
}
