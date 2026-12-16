/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.altair8800.frontpanel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;

import javax.swing.*;

public final class DeviceImpl extends AbstractPlugin implements Device, DeviceContext<Integer, Integer> {
    private static final int SENSE_PORT = 0xFF;
    private volatile int addressSwitches;
    private Context8080 bus;
    // Swing objects are owned by the event dispatch thread.
    private DialogBase window;
    private volatile boolean destroyed;

    public DeviceImpl(long pluginId, ApplicationApi api, PluginSettings settings) {
        super(pluginId, api, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        Context8080 cpu = applicationApi.getContextPool().get(pluginID, Context8080.class);
        if (!cpu.isFrontPanelSupported()) {
            throw new PluginInitializationException("Altair front panel requires an Intel 8080 CPU context with front panel support");
        }
        if (!cpu.attachDevice(SENSE_PORT, this)) {
            throw new PluginInitializationException("Altair front panel could not attach sense switches to port FFh");
        }
        bus = cpu;
        bus.setBusCaptureEnabled(isGuiSupported());
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getGUI() != null;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void showGUI(JFrame parent) {
        if (!isGuiSupported() || destroyed) return;
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showGUI(parent));
            return;
        }
        if (window == null) {
            FrontPanel panel = new FrontPanel(applicationApi.getGUI(), applicationApi.getMachineControl(), bus, this);
            String title = getPluginDescriptor().title();
            window = new DialogBase(parent, title, false) {
                {
                    setDefaultCloseOperation(HIDE_ON_CLOSE);
                    buildContent();
                }

                @Override
                protected JComponent initializeComponents() {
                    return panel.component();
                }
            };
            window.setMinimumSize(window.getSize());
        }
        window.setVisible(true);
        window.toFront();
    }

    @Override
    public void destroy() {
        destroyed = true;
        if (bus != null) {
            bus.detachDevice(SENSE_PORT, this);
            bus.setBusCaptureEnabled(false);
        }
        if (isGuiSupported()) SwingUtilities.invokeLater(() -> {
            if (window != null) {
                window.dispose();
                window = null;
            }
        });
    }

    // Swing changes the switches. The CPU reads them through the sense port.
    void setAddressBit(int bit, boolean selected) {
        int mask = 1 << bit;
        addressSwitches = selected ? addressSwitches | mask : addressSwitches & ~mask;
    }

    int getAddressSwitches() {
        return addressSwitches;
    }

    @Override
    public String getName() {
        return "Altair front panel sense switches";
    }

    @Override
    public Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    public Class<Integer> getWriteType() {
        return Integer.class;
    }

    @Override
    public Integer readData(int port) {
        return addressSwitches >>> 8;
    }

    @Override
    public void writeData(int port, Integer value) {
    }
}
