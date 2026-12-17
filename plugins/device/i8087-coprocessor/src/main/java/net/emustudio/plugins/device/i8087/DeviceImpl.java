/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

public final class DeviceImpl extends AbstractPlugin implements Device {
    private final NumericCoprocessor coprocessor = new NumericCoprocessor();
    private StatusDialog statusDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, coprocessor, Coprocessor8087.class);
    }

    @Override public void initialize() { coprocessor.reset(); }
    @Override public void reset() { coprocessor.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }

    @Override
    public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        onEventThread(() -> {
            if (statusDialog == null || !statusDialog.isDisplayable()) {
                statusDialog = new StatusDialog(parent, applicationApi.getGUI(), coprocessor);
            }
            statusDialog.setVisible(true);
            statusDialog.toFront();
        });
    }

    @Override
    public void destroy() {
        if (!isGuiSupported()) return;
        onEventThread(() -> {
            if (statusDialog != null) statusDialog.dispose();
            statusDialog = null;
        });
    }

    private static void onEventThread(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else SwingUtilities.invokeLater(action);
    }
}
