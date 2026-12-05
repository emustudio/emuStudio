/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "Intel 8087",
        description = "Numeric coprocessor for Intel 8086 and 8088 systems.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    static final String ENABLED = "enabled";

    private final NumericCoprocessor coprocessor;
    private StatusDialog statusDialog;
    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        coprocessor = new NumericCoprocessor(settings.getBoolean(ENABLED).orElse(true));
        api.getContextPool().register(id, coprocessor, Coprocessor8087.class);
    }

    @Override public void initialize() { coprocessor.reset(); }
    @Override public void reset() { coprocessor.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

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
    public void showSettings(JFrame parent) {
        if (parent == null || !isShowSettingsSupported()) return;
        onEventThread(() -> {
            if (settingsDialog == null || !settingsDialog.isDisplayable()) {
                settingsDialog = new SettingsDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), settings);
            }
            settingsDialog.setVisible(true);
            settingsDialog.toFront();
        });
    }

    @Override
    public void destroy() {
        if (!isGuiSupported()) return;
        onEventThread(() -> {
            if (statusDialog != null) statusDialog.dispose();
            if (settingsDialog != null) settingsDialog.dispose();
            statusDialog = null;
            settingsDialog = null;
        });
    }

    private static void onEventThread(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else SwingUtilities.invokeLater(action);
    }
}
