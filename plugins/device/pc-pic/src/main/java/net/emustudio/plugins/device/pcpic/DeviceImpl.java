/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;

import javax.swing.JFrame;
import net.emustudio.plugins.device.pcpic.api.PicContext;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "Intel 8259A PIC",
        description = "Programmable interrupt controller for 808x and ISA computers.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final Pic8259 controller = new Pic8259();

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, controller, PicContext.class);
        api.getContextPool().register(id, controller, DeviceContext.class);
    }

    @Override public void initialize() { controller.reset(); }
    @Override public void reset() { controller.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (parent != null && isGuiSupported()) applicationApi.getDialogs().showInfo(controller.snapshot(), "8259A PIC");
    }

    @Override public void showSettings(JFrame parent) {
        if (isShowSettingsSupported()) applicationApi.getDialogs().showInfo("Single edge-triggered controller.\nEight interrupt lines. Guest programs the vector base and interrupt mask.", "8259A PIC settings");
    }
}
