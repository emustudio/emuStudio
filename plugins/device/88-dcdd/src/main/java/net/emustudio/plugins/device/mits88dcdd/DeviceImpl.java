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
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.drive.DiskController;
import net.emustudio.plugins.device.mits88dcdd.gui.DiskWindow;
import net.emustudio.plugins.device.mits88dcdd.ports.ControlPort;
import net.emustudio.plugins.device.mits88dcdd.ports.DataPort;
import net.emustudio.plugins.device.mits88dcdd.ports.StatusPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * MITS 88-DCDD floppy disk controller with up to 16 8" drives. It is attached to three CPU ports.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private final List<Integer> attachedPorts = new ArrayList<>();
    private Context8080 cpu;
    private DcddSettings dcddSettings;
    private DiskController controller;
    private CpmFormatCatalog catalog = new CpmFormatCatalog(List.of());
    @SuppressWarnings("rawtypes")
    private CompilerContext compiler;
    private CpmProgramLoader programLoader;
    private DiskWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        dcddSettings = new DcddSettings(settings);
        cpu = applicationApi.getContextPool().getOrThrow(Context8080.class);
        controller = new DiskController(cpu, dcddSettings);

        attach(dcddSettings.getStatusPort(), new StatusPort(controller));
        attach(dcddSettings.getControlPort(), new ControlPort(controller));
        attach(dcddSettings.getDataPort(), new DataPort(controller));

        mountImages();
        loadCatalog();

        compiler = applicationApi.getContextPool().get(CompilerContext.class).orElse(null);
        if (compiler != null) {
            programLoader = new CpmProgramLoader(controller, dcddSettings, catalog, applicationApi.getDialogs());
            compiler.addProgramLoader("CP/M disk", programLoader);
        }
    }

    private void attach(int port, DeviceContext<Byte> device) throws PluginInitializationException {
        if (!cpu.attachDevice(port, device)) {
            throw new PluginInitializationException("88-DCDD cannot use the port " + Numbers.formatHex(port, 8)
                    + ", another device uses it");
        }
        attachedPorts.add(port);
    }

    private void mountImages() {
        for (int i = 0; i < DcddSettings.DRIVES_COUNT; i++) {
            Optional<Path> image = dcddSettings.getImage(i);
            if (image.isPresent()) {
                try {
                    controller.getDrive(i).mount(image.get());
                } catch (IOException e) {
                    String message = "Cannot mount " + image.get() + " to drive " + controller.getDrive(i).getLetter()
                            + ": " + e.getMessage();
                    LOGGER.error(message, e);
                    applicationApi.getDialogs().showError(message, getDescriptor().getTitle());
                }
            }
        }
    }

    private void loadCatalog() {
        Path file = dcddSettings.getCpmFormatCatalog();
        try {
            catalog = CpmFormatCatalog.load(file);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("CP/M formats are not available; programs cannot be loaded to disk images. {}", e.getMessage());
        }
    }

    @Override
    public void reset() {
        if (controller != null) {
            controller.reset();
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void destroy() {
        if (compiler != null) {
            compiler.removeProgramLoader(programLoader);
        }
        if (cpu != null) {
            for (int port : attachedPorts) {
                cpu.detachDevice(port);
            }
            attachedPorts.clear();
        }
        if (controller != null) {
            controller.destroy();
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
            window = new DiskWindow(applicationApi.getGUI(), applicationApi.getDialogs(), getDescriptor().getTitle(),
                    controller, dcddSettings, catalog);
        }
        window.show();
    }
}
