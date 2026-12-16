/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class DeviceImpl extends AbstractPlugin implements Device {
    static final String IRQ = "irq", DMA_CHANNEL = "dmaChannel", OPTION_ROM = "firmwareFileName";
    static final int DEFAULT_IRQ = 5, DEFAULT_DMA_CHANNEL = 3;

    private final DiskDrive[] drives;
    private final FixedDiskController controller;
    private StatusDialog statusDialog;
    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        drives = new DiskDrive[]{new DiskDrive(settings, 0), new DiskDrive(settings, 1)};
        controller = new FixedDiskController(drives[0], drives[1]);
        api.getContextPool().register(id, controller, PcDiskContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        int irq = settings.getInt(IRQ).orElse(DEFAULT_IRQ);
        int dmaChannel = settings.getInt(DMA_CHANNEL).orElse(DEFAULT_DMA_CHANNEL);
        if (irq < 0 || irq > 7 || dmaChannel < 0 || dmaChannel > 3) {
            throw new PluginInitializationException("IRQ must be 0–7 and DMA channel 0–3");
        }
        var pool = applicationApi.getContextPool();
        var dma = pool.get(pluginID, DmaContext.class);
        var pic = pool.get(pluginID, PicContext.class);
        var memory = pool.getMemory(pluginID, Byte.class);
        byte[] rom = loadOptionRom();
        if (rom.length == 0 && Arrays.stream(drives).anyMatch(drive -> !drive.configuredImage().isBlank())) {
            throw new PluginInitializationException("Set firmwareFileName for the Xebec adapter");
        }
        controller.attach(dma, pic, memory, irq, dmaChannel, rom);
        try {
            for (DiskDrive drive : drives) drive.initialize();
        } catch (PluginInitializationException failure) {
            for (DiskDrive drive : drives) drive.close();
            throw failure;
        }
        controller.reset();
    }

    private byte[] loadOptionRom() throws PluginInitializationException {
        String filename = settings.getString(OPTION_ROM).orElse("");
        if (filename.isBlank()) return new byte[0];
        try {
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
        } catch (IOException | RuntimeException error) {
            throw new PluginInitializationException("Xebec firmware: " + error.getMessage(), error);
        }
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
        if (statusDialog == null) {
            statusDialog = new StatusDialog(parent, getPluginDescriptor().title(), applicationApi.getGUI(), controller, drives);
        }
        statusDialog.setVisible(true);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        if (settingsDialog == null || !settingsDialog.isDisplayable()) {
            settingsDialog = new SettingsDialog(parent, getPluginDescriptor().title(), applicationApi.getGUI(),
                    applicationApi.getDialogs(), settings, drives);
        }
        settingsDialog.setVisible(true);
    }

    @Override
    public void destroy() {
        if (settingsDialog != null) settingsDialog.dispose();
        if (statusDialog != null) statusDialog.dispose();
        settingsDialog = null;
        statusDialog = null;
        for (DiskDrive drive : drives) drive.close();
    }
}
