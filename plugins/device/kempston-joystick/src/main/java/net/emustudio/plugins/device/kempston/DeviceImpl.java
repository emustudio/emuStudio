/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.emustudio.plugins.device.zxspectrum.ula.api.SpectrumDisplay;

import javax.swing.JFrame;

@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = "Kempston Joystick",
        description = "Connects host keyboard and gamepad input to the ZX Spectrum Kempston joystick port."
)
public class DeviceImpl extends AbstractPlugin implements Device {
    private final boolean guiSupported;
    private final KempstonJoystick joystick;
    private ZxSpectrumBus bus;
    private KempstonControls controls;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        joystick = new KempstonJoystick(settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        var contexts = applicationApi.getContextPool();
        bus = contexts.get(pluginID, ZxSpectrumBus.class);
        SpectrumDisplay display = guiSupported ? contexts.get(pluginID, SpectrumDisplay.class) : null;
        if (!bus.attachDevice(KempstonJoystick.PORT, joystick, address -> true, address -> false)) {
            throw new PluginInitializationException("Cannot attach Kempston joystick to port 0x1F");
        }
        if (display != null) {
            controls = new KempstonControls(joystick, applicationApi.getDialogs(), applicationApi.getGUI());
            display.setInputAccessory(controls);
        }
    }

    @Override
    public void destroy() {
        joystick.setActive(false);
        if (bus != null) {
            bus.detachDevice(KempstonJoystick.PORT, joystick);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return controls != null;
    }

    @Override
    public void showSettings(JFrame parent) {
        controls.showBindings(parent);
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }
}
