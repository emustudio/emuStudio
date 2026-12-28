/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.altair8800.frontpanel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus;
import net.emustudio.plugins.device.altair8800.frontpanel.gui.FrontPanelWindow;

/**
 * Front panel of Altair 8800.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    static final int SENSE_PORT = 0xFF;

    private final AddressSwitches switches = new AddressSwitches();
    private Context8080 cpu; // null if the port is not attached
    private FrontPanelBus bus;
    private volatile FrontPanelWindow window;

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        Context8080 context = applicationApi.getContextPool().getOrThrow(Context8080.class);
        bus = applicationApi.getContextPool().getOrThrow(FrontPanelBus.class);
        if (!context.attachDevice(SENSE_PORT, switches)) {
            throw new PluginInitializationException("Altair front panel cannot use the port 0xFF, another device uses it");
        }
        cpu = context;
    }

    @Override
    public void reset() {
        // the switches keep their positions
    }

    @Override
    public void destroy() {
        if (cpu != null) {
            cpu.detachDevice(SENSE_PORT);
            cpu = null;
        }
        FrontPanelWindow window = this.window;
        if (window != null) {
            window.destroy();
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return true;
    }

    @Override
    public void showGUI() {
        if (window == null) {
            window = new FrontPanelWindow(applicationApi.getGUI(), getDescriptor().getTitle(),
                    applicationApi.getMachineControl(), bus, switches);
        }
        window.show();
    }
}
