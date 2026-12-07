/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.plus3;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;

import javax.swing.JFrame;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.IntConsumer;

public final class DeviceImpl extends AbstractPlugin implements Device {
    static final String IMAGE_FILE_NAME = "imageFileName";
    private static final List<FileType> IMAGE_TYPES = List.of(new FileType("Spectrum +3 disk images", "dsk", "edsk"));
    private final FloppyController controller = new FloppyController();
    private ZxSpectrumBus bus;
    private DriveDialog driveDialog;
    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        String path = settings.getString(IMAGE_FILE_NAME).orElse("");
        if (!path.isBlank()) {
            try {
                controller.mount(DskImage.open(Path.of(path)));
            } catch (IOException | InvalidPathException error) {
                throw new PluginInitializationException("Cannot mount the +3 startup disk image '" + path
                        + "': " + error.getMessage(), error);
            }
        }
        bus = applicationApi.getContextPool().get(pluginID, ZxSpectrumBus.class);
        forEachPort(port -> bus.attachDevice(port, controller, FloppyController::readsPort, FloppyController::writesPort));
    }

    @Override
    public void reset() {
        controller.reset();
    }

    @Override
    public void destroy() {
        if (bus != null) {
            forEachPort(port -> bus.detachDevice(port, controller));
            bus = null;
        }
        controller.reset();
        controller.mount(null);
        if (driveDialog != null) {
            driveDialog.dispose();
            driveDialog = null;
        }
        if (settingsDialog != null) {
            settingsDialog.dispose();
            settingsDialog = null;
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getGUI() != null;
    }

    @Override
    public boolean isShowSettingsSupported() {
        return isGuiSupported();
    }

    @Override
    public void showGUI(JFrame parent) {
        if (isGuiSupported()) {
            if (driveDialog == null || !driveDialog.isDisplayable()) {
                driveDialog = new DriveDialog(parent, getPluginDescriptor().title(), applicationApi.getGUI(),
                        applicationApi.getDialogs(), controller);
            }
            driveDialog.setVisible(true);
        }
    }

    @Override
    public void showSettings(JFrame parent) {
        if (isShowSettingsSupported()) {
            if (settingsDialog == null || !settingsDialog.isDisplayable()) {
                settingsDialog = new SettingsDialog(parent, getPluginDescriptor().title(), applicationApi.getGUI(),
                        applicationApi.getDialogs(), settings);
            }
            settingsDialog.setVisible(true);
        }
    }

    private static void forEachPort(IntConsumer operation) {
        for (int port = 0; port < 256; port++) {
            if ((port & 2) == 0) {
                operation.accept(port);
            }
        }
    }

    static Optional<Path> chooseImage(Dialogs dialogs, String action, String current) {
        Path hint = null;
        if (!current.isBlank()) {
            try {
                hint = Path.of(current);
            } catch (InvalidPathException ignored) {
                // Let the picker replace an invalid path.
            }
        }
        return dialogs.chooseFile("Open disk image", action, hint, false, IMAGE_TYPES);
    }
}
