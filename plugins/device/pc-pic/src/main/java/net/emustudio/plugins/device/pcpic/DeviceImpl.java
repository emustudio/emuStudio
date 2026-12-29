/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.pcpic.api.PicContext;

public class DeviceImpl extends AbstractPlugin implements Device {
    private final Pic8259 controller = new Pic8259();
    private StatusWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(PicContext.class, controller);
    }

    @Override
    public void initialize() {
    }

    @Override
    public void reset() {
        controller.reset();
    }

    @Override
    public void destroy() {
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getRunMode().isGui();
    }

    @Override
    public void showGUI() {
        if (!isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new StatusWindow(getDescriptor().getTitle(), applicationApi.getGUI(), controller);
        }
        window.show();
    }
}
