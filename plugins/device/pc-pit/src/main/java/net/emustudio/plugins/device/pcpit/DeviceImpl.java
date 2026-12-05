/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.pcpit.api.PitContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "Intel 8253 PIT",
        description = "Three-channel programmable interval timer.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final Pit8253 controller = new Pit8253();
    private StatusDialog statusDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, controller, PitContext.class);
    }

    @Override
    public void initialize() {
        controller.reset();
    }

    @Override
    public void reset() {
        controller.reset();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getGUI() != null;
    }

    @Override
    public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        onEventThread(() -> {
            if (statusDialog == null) {
                statusDialog = new StatusDialog(parent, applicationApi.getGUI(), controller);
            }
            statusDialog.setVisible(true);
            statusDialog.toFront();
        });
    }

    @Override
    public void destroy() {
        if (!isGuiSupported()) return;
        onEventThread(() -> {
            if (statusDialog != null) {
                statusDialog.dispose();
                statusDialog = null;
            }
        });
    }

    private static void onEventThread(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else SwingUtilities.invokeLater(action);
    }
}
