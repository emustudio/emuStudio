/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "PC Display",
        description = "IBM-compatible RGBI color graphics or monochrome text adapter.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final PcVideo video;
    private final String adapter;
    private Path textFile;
    private DisplayWindow display;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        adapter = settings.getString("display").orElse("CGA");
        video = new PcVideo(adapter.equals("MDA"));
        api.getContextPool().register(id, video, VideoContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        if (!adapter.equals("CGA") && !adapter.equals("MDA")) {
            throw new PluginInitializationException("display must be CGA or MDA");
        }
        video.attach(applicationApi.getContextPool().getMemory(pluginID, Byte.class));
        String textFileName = settings.getString("screenTextFileName").orElse("");
        textFile = textFileName.isBlank() ? null : Path.of(textFileName);
        video.reset();
    }

    @Override
    public void reset() {
        video.reset();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getGUI() != null;
    }

    @Override
    public boolean isShowSettingsSupported() {
        return isGuiSupported();
    }

    @Override
    public void showGUI(JFrame parent) {
        if (!isGuiSupported()) return;
        Runnable show = () -> {
            if (display == null) {
                display = new DisplayWindow(parent, video, video.keyboard, video.keyboardFocus);
            }
            display.open();
        };
        if (SwingUtilities.isEventDispatchThread()) show.run();
        else SwingUtilities.invokeLater(show);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), settings);
        settingsDialog.setVisible(true);
    }

    @Override
    public void destroy() {
        SettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        DisplayWindow window = display;
        display = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
    }

    @Override
    public CompletableFuture<Void> stopAutomation() {
        try {
            if (textFile != null) Files.writeString(textFile, video.text());
            return CompletableFuture.completedFuture(null);
        } catch (IOException error) {
            return CompletableFuture.failedFuture(error);
        }
    }
}
