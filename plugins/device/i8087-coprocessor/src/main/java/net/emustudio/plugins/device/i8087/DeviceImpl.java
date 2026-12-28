/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;

public class DeviceImpl extends AbstractPlugin implements Device {
    static final String ENABLED = "enabled";

    private final NumericCoprocessor coprocessor;
    private StatusWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        coprocessor = new NumericCoprocessor(settings.getBoolean(ENABLED).orElse(true));
        applicationApi.getContextPool().register(Coprocessor8087.class, coprocessor);
    }

    @Override
    public void initialize() {
        coprocessor.reset();
    }

    @Override
    public void reset() {
        coprocessor.reset();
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
            window = new StatusWindow(getDescriptor().getTitle(), applicationApi.getGUI(), coprocessor);
        }
        window.show();
    }
}
