/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.JFrame;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.IntPredicate;

public final class DeviceImpl extends AbstractPlugin implements Device {
    static final String ROM_SETTING = "romFileName";
    static final String IMAGE_SETTING = "imageFileName";
    static final String DEFAULT_ROM = "trdos.rom";

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);
    private static final int[] PORTS = {BetaController.STATUS_PORT, BetaController.TRACK_PORT, BetaController.SECTOR_PORT,
            BetaController.DATA_PORT, BetaController.SYSTEM_PORT};

    private final BetaController controller = new BetaController();
    private final boolean guiSupported;
    private ZxSpectrumBus bus;
    private TrDosRom rom;
    private DriveDialog driveDialog;
    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ZxSpectrumBus spectrumBus = applicationApi.getContextPool().get(pluginID, ZxSpectrumBus.class);
        try {
            rom = new TrDosRom(Path.of(settings.getString(ROM_SETTING).orElse(DEFAULT_ROM).trim()));
            String disk = settings.getString(IMAGE_SETTING).orElse("").trim();
            if (!disk.isEmpty()) {
                controller.mount(Path.of(disk));
            }
        } catch (IOException | IllegalArgumentException error) {
            throw new PluginInitializationException("Beta 128 Disk: " + error.getMessage(), error);
        }

        bus = spectrumBus;
        bus.setRomOverlay(rom);
        IntPredicate romActive = ignored -> rom.isActive();
        for (int port : PORTS) {
            bus.attachDevice(port, controller, romActive, romActive);
        }
        bus.addPassedCyclesListener(controller);
    }

    @Override
    public void reset() {
        controller.reset();
        if (rom != null) {
            rom.reset();
        }
    }

    @Override
    public void destroy() {
        if (driveDialog != null) {
            driveDialog.dispose();
            driveDialog = null;
        }
        if (settingsDialog != null) {
            settingsDialog.dispose();
            settingsDialog = null;
        }
        if (bus != null) {
            bus.removePassedCyclesListener(controller);
            for (int port : PORTS) {
                bus.detachDevice(port, controller);
            }
            bus.setRomOverlay(null);
            bus = null;
        }
        try {
            controller.eject();
        } catch (IOException error) {
            LOGGER.warn("Cannot close Beta 128 disk image", error);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return guiSupported;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiSupported) {
            if (driveDialog == null || !driveDialog.isDisplayable()) {
                driveDialog = new DriveDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), controller);
            }
            driveDialog.setVisible(true);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }

    @Override
    public void showSettings(JFrame parent) {
        if (guiSupported) {
            if (settingsDialog == null || !settingsDialog.isDisplayable()) {
                settingsDialog = new SettingsDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(),
                        settings, controller);
            }
            settingsDialog.setVisible(true);
        }
    }
}
