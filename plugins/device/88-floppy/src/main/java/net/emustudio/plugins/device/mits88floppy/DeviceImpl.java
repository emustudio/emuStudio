/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.emustudio.plugins.device.mits88floppy.gui.DiskWindow;
import net.emustudio.plugins.device.mits88floppy.ports.ControlPort;
import net.emustudio.plugins.device.mits88floppy.ports.DataPort;
import net.emustudio.plugins.device.mits88floppy.ports.StatusPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * MITS 88-DCDD (8" drives) or 88-MDS (5.25" minidisk drives) floppy disk controller with up to 16 drives. It is
 * attached to three CPU ports.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private final List<Integer> attachedPorts = new ArrayList<>();
    private Context8080 cpu;
    private FloppySettings floppySettings;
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
        floppySettings = new FloppySettings(settings);
        cpu = applicationApi.getContextPool().getOrThrow(Context8080.class);
        controller = new DiskController(cpu, floppySettings);

        attach(floppySettings.getStatusPort(), new StatusPort(controller));
        attach(floppySettings.getControlPort(), new ControlPort(controller));
        attach(floppySettings.getDataPort(), new DataPort(controller));

        mountImages();
        loadCatalog();

        compiler = applicationApi.getContextPool().get(CompilerContext.class).orElse(null);
        if (compiler != null) {
            programLoader = new CpmProgramLoader(controller, floppySettings, catalog, applicationApi.getDialogs());
            compiler.addProgramLoader("CP/M disk", programLoader);
        }
    }

    private void attach(int port, DeviceContext<Byte> device) throws PluginInitializationException {
        if (!cpu.attachDevice(port, device)) {
            throw new PluginInitializationException("The floppy disk controller cannot use the port " + Numbers.formatHex(port, 8)
                    + ", another device uses it");
        }
        attachedPorts.add(port);
    }

    private void mountImages() {
        for (int i = 0; i < FloppySettings.DRIVES_COUNT; i++) {
            Optional<Path> image = floppySettings.getImage(i).map(DeviceImpl::inMedia);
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

    // A relative path starts in directory "media" of the emuStudio installation
    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    private void loadCatalog() {
        Path file = floppySettings.getCpmFormatCatalog();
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
            window = new DiskWindow(applicationApi.getGUI(), applicationApi.getDialogs(),
                    getDescriptor().getTitle() + " (88-" + controller.getType() + ")", controller, floppySettings, catalog);
        }
        window.show();
    }
}
