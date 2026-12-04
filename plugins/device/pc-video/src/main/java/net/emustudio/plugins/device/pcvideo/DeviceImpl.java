/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "IBM CGA / MDA display adapter",
        description = "IBM-compatible RGBI color graphics or monochrome text adapter.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final PcVideo video;
    private final String adapter;
    private Path screenFile, textFile;
    private DisplayWindow display;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        adapter = settings.getString("display").orElse("CGA");
        video = new PcVideo(adapter.equals("MDA"));
        api.getContextPool().register(id, video, VideoContext.class);
        api.getContextPool().register(id, video, DeviceContext.class);
    }

    @Override public void initialize() throws PluginInitializationException {
        if (!adapter.equals("CGA") && !adapter.equals("MDA")) {
            throw new PluginInitializationException("display must be CGA or MDA");
        }
        video.attach(applicationApi.getContextPool().getMemory(pluginID, Byte.class));
        screenFile = path("screenFileName");
        textFile = path("screenTextFileName");
        video.reset();
    }

    private Path path(String key) {
        String value = settings.getString(key).orElse("");
        return value.isBlank() ? null : Path.of(value);
    }

    @Override public void reset() { video.reset(); }
    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (!isGuiSupported()) return;
        Runnable show = () -> {
            if (display == null) {
                display = new DisplayWindow(parent, applicationApi.getGUI(), video, video.keyboard, video.keyboardFocus);
            }
            display.open();
        };
        if (SwingUtilities.isEventDispatchThread()) show.run();
        else SwingUtilities.invokeLater(show);
    }

    @Override public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        new SettingsDialog(parent, applicationApi.getGUI(), settings).setVisible(true);
    }

    @Override public void destroy() {
        DisplayWindow window = display;
        display = null;
        if (window != null) SwingUtilities.invokeLater(window::dispose);
    }

    @Override public CompletableFuture<Void> stopAutomation() {
        try {
            if (screenFile != null && !ImageIO.write(video.image(), "png", screenFile.toFile())) {
                throw new IOException("Cannot encode PNG " + screenFile);
            }
            if (textFile != null) Files.writeString(textFile, video.text());
            return CompletableFuture.completedFuture(null);
        } catch (IOException error) {
            return CompletableFuture.failedFuture(error);
        }
    }
}
