/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcpit.api.PitContext;

import javax.swing.*;
import java.awt.Font;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "Intel 8253 PIT",
        description = "Three-channel programmable interval timer.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final Pit8253 controller = new Pit8253();

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, controller, PitContext.class);
        api.getContextPool().register(id, controller, DeviceContext.class);
    }

    @Override public void initialize() { controller.reset(); }
    @Override public void reset() { controller.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (parent != null && isGuiSupported()) {
            showDetails(parent, "8253 PIT status", controller.snapshot(), true);
        }
    }

    @Override public void showSettings(JFrame parent) {
        if (isShowSettingsSupported()) {
            showDetails(parent, "8253 PIT configuration",
                    "The motherboard supplies the input clock. The guest programs the mode and reload value for each of the three timer channels.", false);
        }
    }

    private void showDetails(JFrame parent, String title, String text, boolean registers) {
        var gui = applicationApi.getGUI();
        new DialogBase(parent, title, true) {
            { buildContent(); }

            @Override protected JComponent initializeComponents() {
                JTextArea details = gui.textAreaReadOnly(registers ? 6 : 3, 42);
                details.setText(text);
                details.setLineWrap(!registers);
                details.setWrapStyleWord(true);
                if (registers) details.setFont(new Font(Font.MONOSPACED, Font.PLAIN, details.getFont().getSize()));
                details.getAccessibleContext().setAccessibleName(title);
                JPanel panel = gui.panel("insets dialog, wrap", "[grow]", "");
                panel.add(gui.scrollPane(details), "grow");
                JButton close = gui.button("Close");
                close.addActionListener(event -> dispose());
                getRootPane().setDefaultButton(close);
                panel.add(close, "align right");
                return panel;
            }
        }.setVisible(true);
    }
}
