/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcxebec;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcdrive.api.DiskContext;
import net.emustudio.plugins.device.pcdrive.api.DiskGeometry;
import net.emustudio.plugins.device.pcdrive.gui.ControllerSettingsDialog;
import net.emustudio.plugins.device.pcdrive.gui.DiskStatusDialog;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import net.emustudio.plugins.device.pcxebec.api.FixedDiskContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "IBM Xebec fixed-disk adapter",
        description = "8-bit ISA fixed-disk adapter for a 306-cylinder, 4-head, 17-sector drive.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final FixedDiskController controller = new FixedDiskController();
    private DiskStatusDialog status;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, controller, FixedDiskContext.class);
        api.getContextPool().register(id, controller, DeviceContext.class);
    }

    @Override public void initialize() throws PluginInitializationException {
        var pool = applicationApi.getContextPool();
        int irq = settings.getInt("irq").orElse(5);
        int dmaChannel = settings.getInt("dmaChannel").orElse(3);
        if (irq < 0 || irq > 7 || dmaChannel < 0 || dmaChannel > 3) {
            throw new PluginInitializationException("IRQ must be 0–7 and DMA channel 0–3");
        }
        controller.attach(pool.get(pluginID, DmaContext.class), pool.get(pluginID, PicContext.class),
                pool.getMemory(pluginID, Byte.class), irq, dmaChannel);
        DiskContext drive = pool.get(pluginID, DiskContext.class);
        if (DiskGeometry.find(false, drive.sectors()).isEmpty()) {
            throw new PluginInitializationException("IBM Xebec adapter does not support this drive geometry");
        }
        try {
            byte[] rom = loadOptionRom();
            if (drive.isMounted() && rom.length == 0) throw new IOException("Set firmwareFileName for the Xebec adapter");
            controller.mount(drive, rom);
        } catch (IOException | RuntimeException error) {
            throw new PluginInitializationException("Xebec firmware: " + error.getMessage(), error);
        }
        controller.reset();
    }

    private byte[] loadOptionRom() throws IOException {
        String filename = settings.getString("firmwareFileName").orElse("");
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

    @Override public void reset() { controller.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        if (status == null) status = new DiskStatusDialog(parent, "IBM Xebec adapter", applicationApi.getGUI(), controller::snapshot);
        status.setVisible(true);
    }

    @Override public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        new ControllerSettingsDialog(parent, "IBM Xebec adapter settings", applicationApi.getGUI(),
                applicationApi.getDialogs(), settings, 5, 3, true).setVisible(true);
    }

    @Override public void destroy() {
        DiskStatusDialog window = status;
        status = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
    }
}
