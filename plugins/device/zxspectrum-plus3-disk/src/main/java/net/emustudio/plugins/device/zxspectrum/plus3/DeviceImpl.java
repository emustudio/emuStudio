/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.plus3;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.emustudio.plugins.device.zxspectrum.plus3.gui.DiskWindow;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.IntConsumer;

/**
 * Built-in disk drive of ZX Spectrum +3.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    public static final String IMAGE = "image";

    private volatile ZxSpectrumBus bus;
    private volatile FloppyController controller;

    private DiskWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ZxSpectrumBus newBus = applicationApi.getContextPool().getOrThrow(ZxSpectrumBus.class);
        FloppyController newController = new FloppyController(newBus::isPagingLocked);
        Optional<Path> image = settings.getPath(IMAGE);
        if (image.isPresent()) {
            try {
                newController.mount(DskImage.open(inMedia(image.get())));
            } catch (IOException e) {
                fileFailed(new PluginInitializationException(IMAGE + ": " + e.getMessage(), e));
            }
        }
        controller = newController;
        bus = newBus;
        forEachPort(port -> newBus.attachDevice(port, newController));
    }

    // Without a file the plugin still works, but nobody would see the message in automation
    private void fileFailed(PluginInitializationException e) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw e;
        }
        LOGGER.warn(e.getMessage(), e);
        applicationApi.getDialogs().showError(e.getMessage(), getDescriptor().getTitle());
    }

    @Override
    public void reset() {
        if (bus != null) {
            controller.reset();
        }
    }

    @Override
    public void destroy() {
        ZxSpectrumBus current = bus;
        if (current != null) {
            bus = null;
            forEachPort(port -> current.detachDevice(port, controller));
        }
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
        if (bus == null || !isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new DiskWindow(getDescriptor().getTitle(), applicationApi, controller, this::saveImage);
        }
        window.show();
    }

    // A relative path starts in directory "media" of the emuStudio installation
    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    private void saveImage(Path image) {
        if (image == null) {
            settings.remove(IMAGE);
        } else {
            settings.set(IMAGE, image);
        }
    }

    private static void forEachPort(IntConsumer action) {
        for (int port = 0; port <= 0xFF; port++) {
            if (FloppyController.isLowByteDecoded(port)) {
                action.accept(port);
            }
        }
    }
}
