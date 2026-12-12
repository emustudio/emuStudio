/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.CompilerOutputContext;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles;
import net.emustudio.plugins.device.mits88dcdd.drive.DriveCollection;
import net.emustudio.plugins.device.mits88dcdd.gui.CompilerSaveContext;
import net.emustudio.plugins.device.mits88dcdd.gui.DiskGui;
import net.emustudio.plugins.device.mits88dcdd.gui.SettingsDialog;
import net.emustudio.plugins.device.mits88dcdd.ports.ControlPort;
import net.emustudio.plugins.device.mits88dcdd.ports.DataPort;
import net.emustudio.plugins.device.mits88dcdd.ports.StatusPort;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;

public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);
    private final DiskSettings diskSettings;
    private final Dialogs dialogs;
    private final boolean guiSupported;
    private final CompilerSaveContext compilerSave;
    private Runnable stopCompilerObservation;

    private DriveCollection drives;
    private CpmDiskFiles cpmFiles;
    private DiskGui gui;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);

        this.diskSettings = new DiskSettings(settings);
        this.guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        this.dialogs = applicationApi.getDialogs();
        compilerSave = guiSupported ? new CompilerSaveContext(applicationApi.getGUI()) : null;
        if (compilerSave != null) {
            applicationApi.getContextPool().register(pluginID, compilerSave, CompilerOutputContext.class);
        }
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
        if (!guiSupported) return;

        cpmFiles = new CpmDiskFiles(drives, applicationApi.getMachineControl());
        compilerSave.connect(cpmFiles);
        for (var drive : drives) drive.addMediaListener(compilerSave::mediaChanged);
        try {
            CompilerContext<ByteCode> compiler = applicationApi.getContextPool().getCompiler(pluginID, ByteCode.class);
            stopCompilerObservation = compiler.addPublicationListener(compilerSave);
        } catch (ContextNotFoundException disconnected) {
            LOGGER.debug("No compatible compiler connected to 88-DCDD: {}", disconnected.getMessage());
        }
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
        if (stopCompilerObservation != null) stopCompilerObservation.run();
        if (compilerSave != null) applicationApi.getContextPool().unregister(pluginID, CompilerOutputContext.class);
        if (settingsDialog != null) settingsDialog.dispose();
        settingsDialog = null;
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
        if (settingsDialog == null || !settingsDialog.isDisplayable()) {
            settingsDialog = new SettingsDialog(parent, diskSettings, drives, applicationApi.getDialogs(),
                    applicationApi.getGUI(), cpmFiles);
        }
        settingsDialog.setVisible(true);
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }
}
