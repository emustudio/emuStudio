/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.drive.DriveCollection;
import net.emustudio.plugins.device.mits88dcdd.gui.DiskGui;
import net.emustudio.plugins.device.mits88dcdd.gui.SettingsDialog;
import net.emustudio.plugins.device.mits88dcdd.ports.ControlPort;
import net.emustudio.plugins.device.mits88dcdd.ports.DataPort;
import net.emustudio.plugins.device.mits88dcdd.ports.StatusPort;

import javax.swing.*;

import static net.emustudio.plugins.device.mits88dcdd.gui.Constants.DIALOG_TITLE;

@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = DIALOG_TITLE,
        description = "Emulates the MITS 88-DCDD floppy controller for the Altair 8800. "
                + "Mount floppy images to boot systems such as Altair DOS or CP/M. The drive window lets you select a drive and inspect its state.",
        documentationUrl = "https://www.emustudio.net/documentation/user/altair8800/88-dcdd"
)
public class DeviceImpl extends AbstractPlugin implements Device {
    private final DiskSettings diskSettings;
    private final Dialogs dialogs;
    private final boolean guiSupported;

    private DriveCollection drives;
    private DiskGui gui;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);

        this.diskSettings = new DiskSettings(settings);
        this.guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        this.dialogs = applicationApi.getDialogs();
    }

    @Override
    public void initialize() throws PluginInitializationException {
        Context8080 cpuContext = applicationApi.getContextPool().get(pluginID, Context8080.class);
        drives = new DriveCollection(cpuContext, diskSettings, dialogs);

        StatusPort statusPort = new StatusPort(drives);
        ControlPort controlPort = new ControlPort(drives);
        DataPort dataPort = new DataPort(drives);
        drives.attach(statusPort, controlPort, dataPort);
        diskSettings.addObserver(() -> {
            try {
                drives.attach(statusPort, controlPort, dataPort);
                drives.reset();
            } catch (PluginInitializationException e) {
                throw new RuntimeException(e);
            }
        });
        drives.reset(!guiSupported);
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiSupported) {
            if (gui == null) {
                gui = new DiskGui(parent, drives, applicationApi.getGUI());
            }
            gui.setVisible(true);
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
    public void destroy() {
        SettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        diskSettings.clearObservers();
        if (gui != null) {
            gui.dispose();
            gui = null;
        }
        if (drives != null) {
            drives.destroy();
        }
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiSupported) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(parent, diskSettings, drives, applicationApi.getDialogs(), applicationApi.getGUI());
        settingsDialog.setVisible(true);
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }
}
