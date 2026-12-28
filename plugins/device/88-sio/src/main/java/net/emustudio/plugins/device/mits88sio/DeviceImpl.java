/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88sio.gui.SioWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * MITS 88-SIO serial board. It connects one terminal to the CPU. The status (control) channel and the data channel are
 * attached to several CPU ports each.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private final List<Integer> attachedPorts = new ArrayList<>();
    private Context8080 cpu;
    private SioSettings sioSettings;
    private UART uart;
    private SioWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        sioSettings = new SioSettings(settings);
        cpu = applicationApi.getContextPool().getOrThrow(Context8080.class);

        DeviceContext<Byte> terminal = null;
        Optional<DeviceContext> device = applicationApi.getContextPool().get(DeviceContext.class);
        if (device.isPresent()) {
            if (device.get().getDataType() != Byte.class) {
                throw new PluginInitializationException("The device connected to 88-SIO must work with bytes, but it uses "
                        + device.get().getDataType().getName());
            }
            terminal = device.get();
        } else {
            LOGGER.warn("No terminal is connected to 88-SIO");
        }

        uart = new UART(cpu, terminal, sioSettings);
        attach(sioSettings.getStatusPorts(), new ControlChannel(uart));
        attach(sioSettings.getDataPorts(), new DataChannel(uart, sioSettings));
        if (cpu.isPassedCyclesSupported()) {
            cpu.addPassedCyclesListener(uart);
        } else {
            LOGGER.warn("The CPU does not count cycles; 88-SIO receives input only when the CPU reads it");
        }
    }

    private void attach(List<Integer> ports, DeviceContext<Byte> channel) throws PluginInitializationException {
        for (int port : ports) {
            if (!cpu.attachDevice(port, channel)) {
                throw new PluginInitializationException("88-SIO cannot use the port " + Numbers.formatHex(port, 8)
                        + ", another device uses it");
            }
            attachedPorts.add(port);
        }
    }

    @Override
    public void reset() {
        if (uart != null) {
            uart.reset();
        }
    }

    @Override
    public void destroy() {
        if (cpu != null) {
            for (int port : attachedPorts) {
                cpu.detachDevice(port);
            }
            attachedPorts.clear();
            cpu.removePassedCyclesListener(uart);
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
            window = new SioWindow(applicationApi.getGUI(), getDescriptor().getTitle(), uart, sioSettings);
        }
        window.show();
    }
}
