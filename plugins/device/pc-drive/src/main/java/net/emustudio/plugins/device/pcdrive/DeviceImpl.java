/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.pcdrive.api.DiskContext;
import net.emustudio.plugins.device.pcdrive.gui.DiskStatusDialog;
import net.emustudio.plugins.device.pcdrive.gui.SettingsDialog;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "PC fixed disk",
        description = "Mounts a sector-linear 512-byte disk image for a connected PC fixed-disk controller.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final DiskDrive drive;
    private DiskStatusDialog status;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        drive = new DiskDrive(false, settings);
        api.getContextPool().register(id, drive, DiskContext.class);
    }

    @Override public void initialize() throws PluginInitializationException { drive.initialize(); }
    @Override public void reset() { drive.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        if (status == null) {
            status = new DiskStatusDialog(parent, getTitle(), applicationApi.getGUI(), drive::snapshot);
        }
        status.setVisible(true);
    }

    @Override public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        new SettingsDialog(parent, getTitle(), applicationApi.getGUI(), applicationApi.getDialogs(), drive, null)
                .setVisible(true);
    }

    @Override public void destroy() {
        DiskStatusDialog window = status;
        status = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
        drive.close();
    }
}
