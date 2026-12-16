/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.pcdma.api.DmaContext;

import javax.swing.*;

public final class DeviceImpl extends AbstractPlugin implements Device {
    private final Dma8237 controller = new Dma8237();
    private StatusDialog statusDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, controller, DmaContext.class);
    }

    private static void onEventThread(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else SwingUtilities.invokeLater(action);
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
}
