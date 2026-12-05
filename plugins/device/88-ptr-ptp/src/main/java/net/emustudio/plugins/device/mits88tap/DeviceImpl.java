/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = "Altair PTR/PTP",
        description = "Emulates the Altair paper tape reader and punch. The configurable CPU ports default to 12h and 13h for SIMH compatibility. "
                + "The reader feeds bytes from a host file to an Altair program. The punch saves bytes written by the program to a host file.",
        documentationUrl = "https://www.emustudio.net/documentation/user/altair8800/88-ptr-ptp"
)
@SuppressWarnings("unused")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final TapePorts ports;
    private final PaperTapeUnit tape;
    private final boolean guiSupported;
    private Context8080 cpu;
    private PaperTapeGui gui;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        ports = TapePorts.load(settings);
        tape = new PaperTapeUnit(ports);
        applicationApi.getContextPool().register(pluginID, tape, PaperTapeContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        Context8080 context = applicationApi.getContextPool().get(pluginID, Context8080.class);
        if (!context.attachDevice(ports.status, tape)) {
            throw new PluginInitializationException(String.format("PTR/PTP cannot attach to CPU status port %02Xh", ports.status));
        }
        if (!context.attachDevice(ports.data, tape)) {
            context.detachDevice(ports.status, tape);
            throw new PluginInitializationException(String.format("PTR/PTP cannot attach to CPU data port %02Xh", ports.data));
        }
        cpu = context;
        if (guiSupported && settings.getBoolean(SettingsDialog.SHOW_GUI_AT_STARTUP).orElse(false)) {
            showGUI(null);
        }
    }

    @Override
    public void reset() {
        tape.rewindReader();
    }

    @Override
    public CompletableFuture<Void> startAutomation() {
        try {
            var reader = settings.getString("readerFileName").map(Path::of);
            var punch = settings.getString("punchFileName").map(Path::of);
            if (reader.isPresent()) {
                if (punch.isPresent() && Files.exists(punch.get()) && Files.isSameFile(reader.get(), punch.get())) {
                    throw new IOException("Paper tape reader and punch require different files");
                }
                tape.attachReader(reader.get());
            }
            if (punch.isPresent()) tape.attachPunch(punch.get());
            return CompletableFuture.completedFuture(null);
        } catch (IOException | RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public void destroy() {
        SettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        if (cpu != null) {
            cpu.detachDevice(ports.status, tape);
            cpu.detachDevice(ports.data, tape);
            cpu = null;
        }
        if (gui != null) {
            gui.dispose();
            gui = null;
        }
        tape.close();
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiSupported) {
            if (gui == null) {
                gui = new PaperTapeGui(parent, tape, applicationApi.getDialogs(), applicationApi.getGUI());
            }
            gui.setVisible(true);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return guiSupported;
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiSupported) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(parent, settings, applicationApi.getDialogs(), applicationApi.getGUI());
        settingsDialog.setVisible(true);
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }
}
