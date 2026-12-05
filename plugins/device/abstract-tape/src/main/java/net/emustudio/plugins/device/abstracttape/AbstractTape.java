/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.emustudio.plugins.device.abstracttape.gui.SettingsDialog;
import net.emustudio.plugins.device.abstracttape.gui.TapeGui;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = "Abstract tape",
        description = "Provides a tape for abstract machines such as RAM and RASP. "
                + "Depending on its connection, the tape supplies program input, collects output, or represents storage registers. Open its window to inspect symbols and the current tape position.",
        documentationUrl = "https://www.emustudio.net/documentation/user/ram/abstract-tape"
)
@SuppressWarnings("unused")
public class AbstractTape extends AbstractPlugin implements Device {
    private final AbstractTapeContextImpl context;
    private final boolean guiSupported;

    private String guiTitle = Device.super.getTitle();
    private TapeGui gui;

    private SettingsDialog settingsDialog;

    public AbstractTape(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);

        this.guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        this.context = new AbstractTapeContextImpl(this::setGUITitle);

        applicationApi.getContextPool().register(pluginID, context, AbstractTapeContext.class);
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void initialize() {
        boolean showAtStartup = settings.getBoolean("showAtStartup").orElse(false);
        if (showAtStartup) {
            showGUI(null);
        }
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiSupported) {
            if (gui == null) {
                boolean alwaysOnTop = settings.getBoolean("alwaysOnTop").orElse(false);
                gui = new TapeGui(parent, getTitle(), context, alwaysOnTop, applicationApi.getDialogs(), applicationApi.getGUI());
            }
            gui.setVisible(true);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return guiSupported;
    }

    @Override
    public String getTitle() {
        return (guiTitle == null) ? Device.super.getTitle() : guiTitle;
    }

    public void setGUITitle(String title) {
        this.guiTitle = Objects.requireNonNull(title);
        if (gui != null) {
            gui.setTitle(title);
        }
    }

    @Override
    public void destroy() {
        SettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        context.stopLoggingSymbols();
        if (gui != null) {
            gui.dispose();
            gui = null;
        }
    }

    @Override
    public void reset() {
        context.reset();
    }

    @Override
    public CompletableFuture<Void> startAutomation() {
        try {
            var input = settings.getString("inputFileName").map(Path::of);
            var output = settings.getString("outputFileName").map(Path::of);
            if (input.isPresent()) {
                if (output.isPresent() && Files.exists(output.get()) && Files.isSameFile(input.get(), output.get())) {
                    throw new IOException("Tape input and output require different files");
                }
                List<String> symbols = Files.readAllLines(input.get());
                context.clear();
                for (int i = 0; i < symbols.size(); i++) {
                    context.writeData(i, TapeSymbol.guess(symbols.get(i)));
                }
            }
            if (output.isPresent()) {
                context.startLoggingSymbols(output.get());
            } else if (!guiSupported && input.isEmpty()) {
                context.startLoggingSymbols();
            }
            return CompletableFuture.completedFuture(null);
        } catch (IOException | RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiSupported) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(parent, settings, applicationApi.getDialogs(), gui, guiTitle, applicationApi.getGUI());
        settingsDialog.setVisible(true);
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }

}
