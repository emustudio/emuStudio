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
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;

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
    private DeviceContext<Integer, Integer> portDevice;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        joystick = new KempstonJoystick(settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        bus = applicationApi.getContextPool().get(pluginID, ZxSpectrumBus.class);
        if (guiSupported) {
            controls = new KempstonControls(joystick, applicationApi.getDialogs(), applicationApi.getGUI());
        }
        portDevice = controls == null ? joystick : controls;
        if (!bus.attachDevice(KempstonJoystick.PORT, portDevice, address -> true, address -> false)) {
            throw new PluginInitializationException("Cannot attach Kempston joystick to port 0x1F");
        }
    }

    @Override
    public void destroy() {
        joystick.setActive(false);
        if (portDevice != null) {
            bus.detachDevice(KempstonJoystick.PORT, portDevice);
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
