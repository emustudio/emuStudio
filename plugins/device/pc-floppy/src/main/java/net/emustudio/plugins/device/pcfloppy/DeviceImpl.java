/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.pcfloppy.gui.ControllerChannels;
import net.emustudio.plugins.device.pcfloppy.gui.SettingsDialog;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "PC Floppy Disk",
        description = "uPD765 diskette controller for four PC floppy drives with DMA and IRQ support.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private static final int DEFAULT_IRQ = 6;
    private static final int DEFAULT_DMA_CHANNEL = 2;

    private final DiskDrive[] drives = new DiskDrive[FloppyContext.DRIVE_COUNT];
    private final FloppyController controller;
    private StatusDialog status;
    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        Arrays.setAll(drives, i -> new DiskDrive(settings, i == 0 ? "" : Character.toString(driveLetter(i))));
        controller = new FloppyController(drives);
        api.getContextPool().register(id, controller, FloppyContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        var pool = applicationApi.getContextPool();
        int irq = settings.getInt("irq").orElse(DEFAULT_IRQ);
        int dmaChannel = settings.getInt("dmaChannel").orElse(DEFAULT_DMA_CHANNEL);
        if (irq < 0 || irq > 7 || dmaChannel < 0 || dmaChannel > 3) {
            throw new PluginInitializationException("IRQ must be 0–7 and DMA channel 0–3");
        }
        controller.attach(pool.get(pluginID, DmaContext.class), pool.get(pluginID, PicContext.class),
                pool.getMemory(pluginID, Byte.class), irq, dmaChannel);
        for (int i = 0; i < drives.length; i++) {
            try {
                drives[i].initialize();
            } catch (PluginInitializationException error) {
                for (DiskDrive drive : drives) drive.close();
                throw new PluginInitializationException("Drive " + driveName(i) + " " + error.getMessage(), error);
            }
        }
        controller.reset();
    }

    @Override
    public void reset() {
        for (DiskDrive drive : drives) drive.reset();
        controller.reset();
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
        Map<String, DiskDrive> namedDrives = new LinkedHashMap<>();
        for (int i = 0; i < drives.length; i++) namedDrives.put(driveName(i), drives[i]);
        var channels = new ControllerChannels(settings, DEFAULT_IRQ, DEFAULT_DMA_CHANNEL);
        settingsDialog = new SettingsDialog(parent, getTitle(), applicationApi.getGUI(), applicationApi.getDialogs(),
                namedDrives, channels);
        settingsDialog.setVisible(true);
    }

    static String driveName(int index) {
        return driveLetter(index) + ":";
    }

    private static char driveLetter(int index) {
        return (char) ('A' + index);
    }

    @Override
    public void destroy() {
        StatusDialog window = status;
        status = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
        SettingsDialog settingsWindow = settingsDialog;
        settingsDialog = null;
        if (settingsWindow != null) SwingUtilities.invokeLater(settingsWindow::dispose);
        for (DiskDrive drive : drives) drive.close();
    }
}
