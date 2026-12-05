/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcdma.api.DmaContext;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.Component;
import java.awt.Font;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "Intel 8237A DMA",
        description = "Four-channel 8-bit DMA controller with external page registers.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final Dma8237 controller = new Dma8237();

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, controller, DmaContext.class);
    }

    @Override public void initialize() { controller.reset(); }
    @Override public void reset() { controller.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }

    @Override public void showGUI(JFrame parent) {
        if (parent != null && isGuiSupported()) {
            var gui = applicationApi.getGUI();
            new DialogBase(parent, "8237A DMA status", true) {
                { buildContent(); }

                @Override protected JComponent initializeComponents() {
                    JPanel panel = gui.panel("insets dialog, fillx, wrap 2", "[grow][]", "");
                    panel.add(gui.scrollPane(createStatusTable(controller.snapshot())), "span, growx");
                    panel.add(gui.label("Snapshot taken when opened"));

                    JButton close = gui.button("Close");
                    close.addActionListener(event -> dispose());
                    getRootPane().setDefaultButton(close);
                    panel.add(close, "align right");
                    return panel;
                }
            }.setVisible(true);
        }
    }

    private static JTable createStatusTable(Dma8237.ChannelStatus[] channels) {
        String[] columns = {"Channel", "Page:offset", "Count register", "Masked", "Terminal count"};
        Object[][] rows = new Object[channels.length][];
        for (int channel = 0; channel < channels.length; channel++) {
            Dma8237.ChannelStatus status = channels[channel];
            rows[channel] = new Object[]{
                    channel, String.format("%X:%04X", status.page, status.address), String.format("%04Xh", status.count),
                    status.masked ? "Yes" : "No", status.terminalCount ? "Set" : "Clear"
            };
        }
        JTable table = new JTable(new DefaultTableModel(rows, columns) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        });
        table.getAccessibleContext().setAccessibleName("DMA channel registers");
        table.getTableHeader().setReorderingAllowed(false);
        table.setCellSelectionEnabled(true);
        table.setRowHeight(Math.max(table.getRowHeight(), table.getFontMetrics(table.getFont()).getHeight() + 8));

        Font registerFont = new Font(Font.MONOSPACED, Font.PLAIN, table.getFont().getSize());
        DefaultTableCellRenderer registerRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                super.getTableCellRendererComponent(table, value, selected, focused, row, column);
                if (column == 1 || column == 2) setFont(registerFont);
                return this;
            }
        };
        registerRenderer.setHorizontalAlignment(SwingConstants.CENTER);
        table.setDefaultRenderer(Object.class, registerRenderer);

        var header = table.getTableHeader();
        var headerMetrics = header.getFontMetrics(header.getFont());
        for (int column = 0; column < columns.length; column++) {
            table.getColumnModel().getColumn(column).setPreferredWidth(headerMetrics.stringWidth(columns[column]) + 24);
        }
        table.setPreferredScrollableViewportSize(table.getPreferredSize());
        return table;
    }
}
