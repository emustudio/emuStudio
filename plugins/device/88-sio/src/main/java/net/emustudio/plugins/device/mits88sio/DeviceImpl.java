/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88sio.gui.SioWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URISyntaxException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.security.CodeSource;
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
    private String connectedDevice = "none";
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
            connectedDevice = findPluginTitle(terminal.getClass()).orElse("unknown");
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
            window = new SioWindow(applicationApi.getGUI(), getDescriptor().getTitle(), connectedDevice, uart, sioSettings);
        }
        window.show();
    }

    /**
     * Finds the title of the plugin which has a class. A context does not know its plugin, but both are in the same JAR.
     *
     * @param contextClass class of a context
     * @return title of the plugin, or empty if the class is not in a plugin JAR
     */
    static Optional<String> findPluginTitle(Class<?> contextClass) {
        CodeSource source = contextClass.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(PluginDescriptor.fromJar(Path.of(source.getLocation().toURI())).getTitle());
        } catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException e) {
            LOGGER.debug("Cannot find the plugin of {}", contextClass.getName(), e);
            return Optional.empty();
        }
    }
}
