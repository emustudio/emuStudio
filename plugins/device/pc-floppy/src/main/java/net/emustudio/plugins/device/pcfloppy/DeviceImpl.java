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
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcdrive.api.DiskContext;
import net.emustudio.plugins.device.pcdrive.api.DiskGeometry;
import net.emustudio.plugins.device.pcdrive.gui.ControllerSettingsDialog;
import net.emustudio.plugins.device.pcdrive.gui.DiskStatusDialog;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "PC diskette controller (uPD765)",
        description = "PC-compatible 360 KiB floppy disk controller with DMA and IRQ support.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final FloppyController controller = new FloppyController();
    private DiskStatusDialog status;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, controller, FloppyContext.class);
        api.getContextPool().register(id, controller, DeviceContext.class);
    }

    @Override public void initialize() throws PluginInitializationException {
        var pool = applicationApi.getContextPool();
        int irq = settings.getInt("irq").orElse(6);
        int dmaChannel = settings.getInt("dmaChannel").orElse(2);
        if (irq < 0 || irq > 7 || dmaChannel < 0 || dmaChannel > 3) {
            throw new PluginInitializationException("IRQ must be 0–7 and DMA channel 0–3");
        }
        controller.attach(pool.get(pluginID, DmaContext.class), pool.get(pluginID, PicContext.class),
                pool.getMemory(pluginID, Byte.class), irq, dmaChannel);
        DiskContext drive = pool.get(pluginID, DiskContext.class);
        if (DiskGeometry.find(true, drive.sectors()).isEmpty()) {
            throw new PluginInitializationException("PC diskette controller does not support this drive geometry");
        }
        controller.mount(drive);
        controller.reset();
    }

    @Override public void reset() { controller.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        if (status == null) status = new DiskStatusDialog(parent, "PC diskette controller", applicationApi.getGUI(), controller::snapshot);
        status.setVisible(true);
    }

    @Override public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        new ControllerSettingsDialog(parent, "PC diskette controller settings", applicationApi.getGUI(),
                applicationApi.getDialogs(), settings, 6, 2, false).setVisible(true);
    }

    @Override public void destroy() {
        DiskStatusDialog window = status;
        status = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
    }
}
