/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;

final class StatusDialog extends DialogBase {
    private final GUI gui;
    private final Dma8237 controller;
    private final Timer refreshTimer = new Timer(100, event -> refresh());
    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"Channel", "Page:offset", "Count register", "Masked", "Terminal count"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    StatusDialog(JFrame parent, GUI gui, Dma8237 controller) {
        super(parent, "8237A DMA status", false);
        this.gui = gui;
        this.controller = controller;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        refresh();
        JTable table = new JTable(model);
        gui.styleTable(table);
        table.setShowHorizontalLines(true);
        table.setCellSelectionEnabled(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getAccessibleContext().setAccessibleName("DMA channel registers");

        Font registerFont = new Font(Font.MONOSPACED, Font.PLAIN, table.getFont().getSize());
        DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                super.getTableCellRendererComponent(source, value, selected, focused, row, column);
                if (column == 1 || column == 2) setFont(registerFont);
                return this;
            }
        };
        renderer.setHorizontalAlignment(SwingConstants.CENTER);
        table.setDefaultRenderer(Object.class, renderer);

        var headerMetrics = table.getTableHeader().getFontMetrics(table.getTableHeader().getFont());
        for (int column = 0; column < model.getColumnCount(); column++) {
            int width = headerMetrics.stringWidth(model.getColumnName(column)) + 24;
            table.getColumnModel().getColumn(column).setPreferredWidth(width);
        }
        table.setPreferredScrollableViewportSize(table.getPreferredSize());

        JPanel panel = gui.panel("insets dialog, fillx, wrap", "[grow]", "");
        panel.add(gui.scrollPane(table), "growx");
        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(close);
        panel.add(close, "align right");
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
        var channels = controller.snapshot();
        model.setRowCount(channels.length);
        for (int channel = 0; channel < channels.length; channel++) {
            var status = channels[channel];
            update(channel, 0, channel);
            update(channel, 1, String.format("%X:%04X", status.page, status.address));
            update(channel, 2, String.format("%04Xh", status.count));
            update(channel, 3, status.masked ? "Yes" : "No");
            update(channel, 4, status.terminalCount ? "Set" : "Clear");
        }
    }

    // Skips unchanged cells so the periodic refresh does not repaint the whole table.
    private void update(int row, int column, Object value) {
        if (!value.equals(model.getValueAt(row, column))) model.setValueAt(value, row, column);
    }
}
