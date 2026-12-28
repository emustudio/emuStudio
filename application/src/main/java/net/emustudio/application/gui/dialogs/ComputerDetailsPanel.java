/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.TreeMap;

/**
 * Shows plugins of a computer and their settings, as they are in the configuration. Nothing can be edited here.
 */
final class ComputerDetailsPanel extends JPanel {
    private static final int KEY_WIDTH = 180;
    private static final int MIN_ROW_HEIGHT = 26;
    private static final int GAP = 10;

    private final JPanel rows = new JPanel();

    ComputerDetailsPanel() {
        super(new BorderLayout());
        rows.setLayout(new BoxLayout(rows, BoxLayout.PAGE_AXIS));
        setBorder(BorderFactory.createEmptyBorder(4, GAP, GAP, GAP));
        add(rows, BorderLayout.NORTH);
    }

    /**
     * Shows a computer.
     *
     * @param computer computer; null to show nothing
     */
    void showComputer(ComputerConfig computer) {
        rows.removeAll();
        if (computer != null) {
            computer.getCPU().ifPresent(plugin -> addPlugin("CPU", plugin));
            computer.getMemory().ifPresent(plugin -> addPlugin("Memory", plugin));
            computer.getCompiler().ifPresent(plugin -> addPlugin("Compiler", plugin));
            computer.getDevices().forEach(plugin -> addPlugin("Device (" + plugin.getPluginName() + ")", plugin));
        }
        rows.revalidate();
        rows.repaint();
    }

    private void addPlugin(String title, PluginConfig plugin) {
        DefaultTableModel model = new DefaultTableModel(0, 2) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        model.addRow(new Object[]{"name", plugin.getPluginName()});
        model.addRow(new Object[]{"path", plugin.getPluginFile()});
        // PluginConfig.getPluginSettings() would add missing settings to the configuration
        addSettings(model, "", plugin.getConfig().get("settings"));

        JTable table = new JTable(model) {
            @Override
            public String getToolTipText(MouseEvent e) {
                int row = rowAtPoint(e.getPoint());
                return (row < 0) ? null : String.valueOf(getValueAt(row, 1));
            }
        };
        table.getAccessibleContext().setAccessibleName(title);
        table.setRowHeight(Math.max(MIN_ROW_HEIGHT, table.getFontMetrics(table.getFont()).getHeight() + 4));
        TableColumn keys = table.getColumnModel().getColumn(0);
        keys.setPreferredWidth(KEY_WIDTH);
        keys.setMaxWidth(KEY_WIDTH);

        JLabel heading = new JLabel(title);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        JPanel row = new JPanel(new BorderLayout(0, 6));
        row.setBorder(BorderFactory.createEmptyBorder(11, 0, 0, 0));
        row.add(heading, BorderLayout.NORTH);
        row.add(table, BorderLayout.CENTER);
        rows.add(row);
    }

    private static void addSettings(DefaultTableModel model, String prefix, UnmodifiableConfig settings) {
        if (settings == null) {
            return;
        }
        new TreeMap<>(settings.valueMap()).forEach((key, value) -> {
            if (value instanceof UnmodifiableConfig) {
                addSettings(model, prefix + key + ".", (UnmodifiableConfig) value);
            } else {
                model.addRow(new Object[]{prefix + key, value});
            }
        });
    }
}
