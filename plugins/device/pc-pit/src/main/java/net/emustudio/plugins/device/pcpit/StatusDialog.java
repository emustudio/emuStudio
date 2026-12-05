/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.Font;
import java.util.Locale;

final class StatusDialog extends DialogBase {
    private static final String[] MODES = {
            "0 · Interrupt on terminal count", "1 · Hardware one-shot", "2 · Rate generator",
            "3 · Square wave", "4 · Software strobe", "5 · Hardware strobe"
    };

    private final GUI gui;
    private final Pit8253 controller;
    private final Timer refreshTimer = new Timer(100, event -> refresh());
    private final DefaultTableModel model = new DefaultTableModel(new String[]{"Channel", "Mode", "Counting", "Count"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    StatusDialog(JFrame parent, GUI gui, Pit8253 controller) {
        super(parent, "8253 PIT status", false);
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
        table.setRowMargin(1);
        table.getAccessibleContext().setAccessibleName("PIT channels");
        table.getTableHeader().setReorderingAllowed(false);
        var columns = table.getColumnModel();
        var metrics = table.getFontMetrics(table.getFont());
        columns.getColumn(0).setPreferredWidth(metrics.stringWidth("Channel") + 20);
        columns.getColumn(1).setPreferredWidth(metrics.stringWidth(MODES[0]) + 20);
        columns.getColumn(2).setPreferredWidth(metrics.stringWidth("Counting") + 20);

        JTextArea count = new JTextArea(3, 0);
        count.setFont(new Font(Font.MONOSPACED, Font.PLAIN, table.getFont().getSize()));
        count.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
        count.setText("Bin  0000 0000 0000 0000");
        columns.getColumn(3).setPreferredWidth(count.getPreferredSize().width);
        columns.getColumn(3).setCellRenderer((source, value, selected, focused, row, column) -> {
            count.setText(value.toString());
            count.setForeground(selected ? source.getSelectionForeground() : source.getForeground());
            count.setBackground(selected ? source.getSelectionBackground() : source.getBackground());
            return count;
        });
        table.setRowHeight(count.getPreferredSize().height + table.getRowMargin());
        table.setPreferredScrollableViewportSize(table.getPreferredSize());

        JPanel panel = gui.panel("insets dialog, fill, wrap", "[grow]", "[grow][]");
        panel.add(gui.scrollPane(table), "grow");
        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(close);
        panel.add(close, "alignx right, gaptop 6");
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
        model.setRowCount(channels.size());
        for (int channel = 0; channel < channels.size(); channel++) {
            var status = channels.get(channel);
            model.setValueAt(channel, channel, 0);
            model.setValueAt(MODES[status.mode], channel, 1);
            model.setValueAt(status.bcd ? "BCD" : "Binary", channel, 2);
            model.setValueAt(formatCount(status), channel, 3);
        }
    }

    private static String formatCount(Pit8253.ChannelStatus status) {
        String bits = Integer.toBinaryString(status.registerValue | 0x10000);
        String binary = bits.substring(1, 5) + " " + bits.substring(5, 9) + " "
                + bits.substring(9, 13) + " " + bits.substring(13, 17);
        return String.format(Locale.ROOT, "Dec  %d\nHex  %04Xh\nBin  %s", status.count, status.registerValue, binary);
    }
}
