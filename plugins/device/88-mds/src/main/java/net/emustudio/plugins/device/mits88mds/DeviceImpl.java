/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88mds;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88mds.gui.MdsWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * MITS 88-MDS minidisk controller. It uses the same ports as 88-DCDD.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private final MdsController controller = new MdsController();
    private final MdsSettings mdsSettings;
    private final List<Integer> attachedPorts = new ArrayList<>();
    private Context8080 cpu;
    private MdsWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        this.mdsSettings = new MdsSettings(settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        cpu = applicationApi.getContextPool().getOrThrow(Context8080.class);
        attach(MdsController.STATUS_PORT, controller.statusPort());
        attach(MdsController.CONTROL_PORT, controller.controlPort());
        attach(MdsController.DATA_PORT, controller.dataPort());
        mountImages();
    }

    private void attach(int port, DeviceContext<Byte> device) throws PluginInitializationException {
        if (!cpu.attachDevice(port, device)) {
            throw new PluginInitializationException("88-MDS cannot use the port " + Numbers.formatHex(port, 8)
                    + ", another device uses it");
        }
        attachedPorts.add(port);
    }

    // A relative path starts in directory "media" of the emuStudio installation
    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    private void mountImages() {
        for (int drive = 0; drive < MdsController.DRIVE_COUNT; drive++) {
            Optional<Path> image = mdsSettings.getImage(drive).map(DeviceImpl::inMedia);
            if (image.isPresent()) {
                try {
                    controller.attach(drive, image.get());
                } catch (IOException e) {
                    String message = "Cannot mount " + image.get() + " to drive " + drive + ": " + e.getMessage();
                    LOGGER.error(message, e);
                    applicationApi.getDialogs().showError(message, getDescriptor().getTitle());
                }
            }
        }
    }

    @Override
    public void reset() {
        controller.reset();
    }

    @Override
    public void destroy() {
        for (int port : attachedPorts) {
            cpu.detachDevice(port);
        }
        attachedPorts.clear();
        controller.close();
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
            window = new MdsWindow(applicationApi.getGUI(), applicationApi.getDialogs(), getDescriptor().getTitle(),
                    controller, mdsSettings);
        }
        window.show();
    }
}
