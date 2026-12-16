/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.pcpic.api.PicContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

public final class DeviceImpl extends AbstractPlugin implements Device {
    private final Pic8259 controller = new Pic8259();
    private StatusDialog statusDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, controller, PicContext.class);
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
        // Automation passes no parent; the status window opens only on request.
        if (parent == null) return;
        if (statusDialog == null) {
            statusDialog = new StatusDialog(parent, applicationApi.getGUI(), controller);
        }
        statusDialog.setVisible(true);
    }

    @Override
    public void destroy() {
        if (isGuiSupported()) {
            SwingUtilities.invokeLater(() -> {
                if (statusDialog != null) statusDialog.dispose();
            });
        }
    }
}
