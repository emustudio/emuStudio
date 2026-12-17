/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.SleepUtils;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.brainduck.BrainCPUContext;
import net.emustudio.plugins.device.vt100.gui.SettingsDialog;
import net.emustudio.plugins.device.vt100.gui.TerminalWindow;

import javax.swing.*;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

@SuppressWarnings("unused")
public class DeviceImpl extends AbstractPlugin implements Device {
    private final TerminalSettings terminalSettings;
    private final Display display;
    private final ContextVt100 context;

    private TerminalWindow terminalWindow;
    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        this.terminalSettings = new TerminalSettings(settings, applicationApi.getDialogs());
        this.display = new Display(terminalSettings.getColumns(), terminalSettings.getRows());
        this.context = new ContextVt100(display, openOutput());
        applicationApi.getContextPool().register(pluginID, context, DeviceContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        try {
            applicationApi.getContextPool().get(pluginID, BrainCPUContext.class).attachDevice(context);
        } catch (ContextNotFoundException e) {
            context.connect(applicationApi.getContextPool().getDevice(pluginID, Byte.class, Byte.class));
        }
        if (!terminalSettings.isGuiSupported()) {
            typeInputFile();
        }
    }

    @Override
    public void reset() {
        context.reset();
    }

    @Override
    public void destroy() {
        if (settingsDialog != null) {
            settingsDialog.dispose();
        }
        if (terminalWindow != null) {
            terminalWindow.dispose();
        }
        try {
            context.close();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot close terminal output " + terminalSettings.getOutputPath(), e);
        }
    }

    @Override
    public void showGUI(JFrame parent) {
        if (!isGuiSupported()) {
            return;
        }
        if (terminalWindow == null) {
            String title = settings.getString("windowTitle").filter(t -> !t.isBlank()).orElse("VT100 Terminal");
            terminalWindow = new TerminalWindow(parent, title, display, context, applicationApi.getDialogs(),
                    applicationApi.getGUI());
        }
        terminalWindow.setVisible(true);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) {
            return;
        }
        if (settingsDialog == null || !settingsDialog.isDisplayable()) {
            settingsDialog = new SettingsDialog(parent, terminalSettings, display, applicationApi.getDialogs(),
                    applicationApi.getGUI());
        }
        settingsDialog.setVisible(true);
    }

    @Override
    public boolean isShowSettingsSupported() {
        return terminalSettings.isGuiSupported();
    }

    @Override
    public boolean isGuiSupported() {
        return terminalSettings.isGuiSupported();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    private OutputStream openOutput() {
        Path path = terminalSettings.getOutputPath();
        if (terminalSettings.isGuiSupported() || path.toString().isBlank()) {
            return OutputStream.nullOutputStream();
        }
        try {
            return Files.newOutputStream(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot open terminal output " + path, e);
        }
    }

    private void typeInputFile() {
        Path path = terminalSettings.getInputPath();
        if (path.toString().isBlank() || (!terminalSettings.isInputConfigured() && Files.notExists(path))) {
            return;
        }
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new IllegalArgumentException("Cannot read terminal input " + path);
        }
        byte[] keys;
        try {
            keys = Files.readAllBytes(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read terminal input " + path, e);
        }
        long delayNanos = terminalSettings.getInputReadDelayMillis() * 1_000_000L;
        for (byte key : keys) {
            context.keyPressed(key);
            if (delayNanos > 0) {
                SleepUtils.preciseSleepNanos(delayNanos);
            }
        }
    }
}
