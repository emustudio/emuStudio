/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public final class DeviceImpl extends AbstractPlugin implements Device {
    private final PcVideo video;
    private final String adapter;
    private Path textFile;
    private DisplayWindow display;
    private XtKeyboardContext keyboard;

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
        if (isGuiSupported()) {
            try {
                keyboard = applicationApi.getContextPool().get(pluginID, XtKeyboardContext.class);
            } catch (ContextNotFoundException absent) {
                // A standalone PC display can run without an XT keyboard.
                keyboard = null;
            }
        }
        String textFileName = settings.getString("outputFileName").orElse("");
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
                display = new DisplayWindow(parent, video, keyboard, applicationApi.getGUI());
            }
            display.open();
        };
        if (SwingUtilities.isEventDispatchThread()) show.run();
        else SwingUtilities.invokeLater(show);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        if (settingsDialog == null || !settingsDialog.isDisplayable()) {
            settingsDialog = new SettingsDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), settings);
        }
        settingsDialog.setVisible(true);
    }

    @Override
    public void destroy() {
        if (settingsDialog != null) settingsDialog.dispose();
        settingsDialog = null;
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
