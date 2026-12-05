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
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcdrive.DiskDrive;
import net.emustudio.plugins.device.pcdrive.gui.ControllerChannels;
import net.emustudio.plugins.device.pcdrive.gui.DiskStatusDialog;
import net.emustudio.plugins.device.pcdrive.gui.SettingsDialog;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "PC floppy drive",
        description = "PC floppy drive and uPD765 diskette controller with DMA and IRQ support.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private static final int DEFAULT_IRQ = 6;
    private static final int DEFAULT_DMA_CHANNEL = 2;

    private final DiskDrive drive;
    private final FloppyController controller;
    private DiskStatusDialog status;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        drive = new DiskDrive(true, settings);
        controller = new FloppyController(drive);
        api.getContextPool().register(id, controller, FloppyContext.class);
    }

    @Override public void initialize() throws PluginInitializationException {
        var pool = applicationApi.getContextPool();
        int irq = settings.getInt("irq").orElse(DEFAULT_IRQ);
        int dmaChannel = settings.getInt("dmaChannel").orElse(DEFAULT_DMA_CHANNEL);
        if (irq < 0 || irq > 7 || dmaChannel < 0 || dmaChannel > 3) {
            throw new PluginInitializationException("IRQ must be 0–7 and DMA channel 0–3");
        }
        controller.attach(pool.get(pluginID, DmaContext.class), pool.get(pluginID, PicContext.class),
                pool.getMemory(pluginID, Byte.class), irq, dmaChannel);
        drive.initialize();
        controller.reset();
    }

    @Override public void reset() {
        drive.reset();
        controller.reset();
    }

    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        if (status == null) {
            status = new DiskStatusDialog(parent, getTitle(), applicationApi.getGUI(),
                    () -> controller.snapshot() + System.lineSeparator().repeat(2) + drive.snapshot());
        }
        status.setVisible(true);
    }

    @Override public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        var channels = new ControllerChannels(settings, DEFAULT_IRQ, DEFAULT_DMA_CHANNEL);
        new SettingsDialog(parent, getTitle(), applicationApi.getGUI(), applicationApi.getDialogs(), drive, channels)
                .setVisible(true);
    }

    @Override public void destroy() {
        DiskStatusDialog window = status;
        status = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
        drive.close();
    }
}
