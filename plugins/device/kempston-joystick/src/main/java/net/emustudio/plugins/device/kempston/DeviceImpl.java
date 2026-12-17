/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;

import javax.swing.JFrame;

public class DeviceImpl extends AbstractPlugin implements Device {
    private final boolean guiSupported;
    private final KempstonJoystick joystick;
    private ZxSpectrumBus bus;
    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        joystick = new KempstonJoystick(settings, LinuxGamepad.defaultDirectory());
    }

    @Override
    public void initialize() throws PluginInitializationException {
        bus = applicationApi.getContextPool().get(pluginID, ZxSpectrumBus.class);
        if (!bus.attachDevice(KempstonJoystick.PORT, joystick)) {
            throw new PluginInitializationException("Cannot attach Kempston joystick to port 0x1F");
        }
    }

    @Override
    public void destroy() {
        if (settingsDialog != null) {
            settingsDialog.dispose();
        }
        joystick.setActive(false);
        if (bus != null) {
            bus.detachDevice(KempstonJoystick.PORT, joystick);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported && bus != null;
    }

    @Override
    public void showSettings(JFrame parent) {
        if (settingsDialog == null || !settingsDialog.isDisplayable()) {
            settingsDialog = new SettingsDialog(parent, joystick, applicationApi.getGUI(), applicationApi.getDialogs());
        }
        settingsDialog.setVisible(true);
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }
}
