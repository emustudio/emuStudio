/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.pcdisk.gui.SettingsDialog;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "PC Hard Disk", description = "8-bit ISA fixed-disk adapter with two raw disk image drives.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    static final String OPTION_ROM = "firmwareFileName";
    private static final int DEFAULT_IRQ = 5;
    private static final int DEFAULT_DMA_CHANNEL = 3;

    private final DiskDrive[] drives;
    private final FixedDiskController controller;
    private StatusDialog status;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        drives = new DiskDrive[]{new DiskDrive(settings, ""), new DiskDrive(settings, "1")};
        controller = new FixedDiskController(drives);
        api.getContextPool().register(id, controller, PcDiskContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        var pool = applicationApi.getContextPool();
        int irq = settings.getInt("irq").orElse(DEFAULT_IRQ);
        int dmaChannel = settings.getInt("dmaChannel").orElse(DEFAULT_DMA_CHANNEL);
        if (irq < 0 || irq > 7 || dmaChannel < 0 || dmaChannel > 3) {
            throw new PluginInitializationException("IRQ must be 0–7 and DMA channel 0–3");
        }
        controller.attach(pool.get(pluginID, DmaContext.class), pool.get(pluginID, PicContext.class), pool.getMemory(pluginID, Byte.class), irq, dmaChannel);
        byte[] rom;
        try {
            rom = loadOptionRom();
        } catch (IOException | RuntimeException error) {
            throw new PluginInitializationException("Xebec firmware: " + error.getMessage(), error);
        }
        if (rom.length == 0 && Arrays.stream(drives).anyMatch(drive -> !drive.configuredImage().isBlank())) {
            throw new PluginInitializationException("Set firmwareFileName for the Xebec adapter");
        }
        try {
            for (DiskDrive drive : drives) drive.initialize();
        } catch (PluginInitializationException failure) {
            for (DiskDrive drive : drives) drive.close();
            throw failure;
        }
        controller.setOptionRom(rom);
        controller.reset();
    }

    private byte[] loadOptionRom() throws IOException {
        String filename = settings.getString(OPTION_ROM).orElse("");
        if (filename.isBlank()) return new byte[0];
        Path path = Path.of(filename);
        long length = Files.size(path);
        if (length < 512 || length > 32768 || length % 512 != 0) {
            throw new IOException(path + " must be a raw PC option ROM of up to 32 KiB");
        }
        byte[] image = Files.readAllBytes(path);
        int declared = (image[2] & 0xff) * 512;
        if ((image[0] & 0xff) != 0x55 || (image[1] & 0xff) != 0xaa || declared == 0 || declared > image.length) {
            throw new IOException(path + " has an invalid option ROM header");
        }
        int checksum = 0;
        for (int i = 0; i < declared; i++) checksum += image[i];
        if ((checksum & 0xff) != 0) throw new IOException(path + " has an invalid option ROM checksum");
        return image;
    }

    @Override
    public void reset() {
        controller.reset();
        for (DiskDrive drive : drives) drive.reset();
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
        if (parent == null || !isGuiSupported()) return;
        if (status == null) {
            status = new StatusDialog(parent, getTitle(), applicationApi.getGUI(), controller, drives);
        }
        status.setVisible(true);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        var gui = applicationApi.getGUI();
        var dialogs = applicationApi.getDialogs();
        var controllerSettings = new XebecSettings(gui, dialogs, settings, DEFAULT_IRQ, DEFAULT_DMA_CHANNEL);
        var driveSettings = new LinkedHashMap<String, DiskDrive>();
        for (int i = 0; i < drives.length; i++) driveSettings.put(driveName(i), drives[i]);
        settingsDialog = new SettingsDialog(parent, getTitle(), gui, dialogs, driveSettings, controllerSettings);
        settingsDialog.setVisible(true);
    }

    static String driveName(int index) {
        return "Drive " + index;
    }

    @Override
    public void destroy() {
        SettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        StatusDialog window = status;
        status = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
        for (DiskDrive drive : drives) drive.close();
    }
}
