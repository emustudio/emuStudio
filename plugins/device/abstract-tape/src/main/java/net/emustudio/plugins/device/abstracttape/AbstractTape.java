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
import net.emustudio.plugins.device.abstracttape.gui.SettingsDialog;
import net.emustudio.plugins.device.abstracttape.gui.TapeGui;

import javax.swing.*;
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
        if (!guiSupported) {
            context.startLoggingSymbols();
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (guiSupported) {
            new SettingsDialog(parent, settings, applicationApi.getDialogs(), gui, guiTitle, applicationApi.getGUI()).setVisible(true);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }

}
