/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.zxspectrum.beta128.gui.DiskWindow;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Beta 128 disk interface: its ROM with TR-DOS and the disk controller, which answers only while the ROM is active.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    public static final String ROM_FILE = "rom_file";
    public static final String IMAGE = "image";
    private static final Path DEFAULT_ROM_FILE = Path.of("zx-spectrum", "trdos.rom");

    private volatile ZxSpectrumBus bus;
    private volatile TrDosRom rom;
    private volatile BetaController controller;

    private DiskWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ZxSpectrumBus newBus = applicationApi.getContextPool().getOrThrow(ZxSpectrumBus.class);
        try {
            rom = new TrDosRom(inMedia(settings.getPath(ROM_FILE).orElse(DEFAULT_ROM_FILE)));
        } catch (IOException e) {
            fileFailed(new PluginInitializationException(ROM_FILE + ": " + e.getMessage(), e));
            return; // The interface is useless without its ROM, so it stays disconnected
        }
        BetaController newController = new BetaController(rom::isActive);
        Optional<Path> image = settings.getPath(IMAGE);
        if (image.isPresent()) {
            try {
                newController.mount(inMedia(image.get()));
            } catch (IOException e) {
                fileFailed(new PluginInitializationException(IMAGE + ": " + e.getMessage(), e));
            }
        }
        controller = newController;
        bus = newBus;

        newBus.setRomOverlay(rom);
        for (int port : BetaController.PORTS) {
            newBus.attachDevice(port, newController);
        }
        newBus.addPassedCyclesListener(newController);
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
            rom.reset();
            controller.reset();
        }
    }

    @Override
    public void destroy() {
        ZxSpectrumBus current = bus;
        if (current == null) {
            return;
        }
        bus = null;
        current.removePassedCyclesListener(controller);
        for (int port : BetaController.PORTS) {
            current.detachDevice(port, controller);
        }
        current.setRomOverlay(null);
        try {
            controller.eject();
        } catch (IOException e) {
            LOGGER.error("Cannot close the disk image", e);
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return bus != null && applicationApi.getRunMode().isGui();
    }

    @Override
    public void showGUI() {
        if (!isGuiSupported()) {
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
}
