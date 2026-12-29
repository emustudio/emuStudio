/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);
    static final String DISPLAY = "display";
    static final String NO_ARTWORK = "no_artwork";
    static final String CGA_FLICKER = "cga_flicker";
    static final String OUTPUT_FILE = "output_file";
    private static final String CGA = "CGA";
    private static final String MDA = "MDA";

    private final String adapter;
    private final PcVideo video;
    private Path outputFile; // null if the text is not saved
    private XtKeyboardContext keyboard; // null if there is none
    private DisplayWindow window; // UI thread only
    private TerminalDisplayWindow terminalWindow; // used in a text terminal instead of the other one

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        adapter = settings.getString(DISPLAY).orElse(CGA);
        video = new PcVideo(adapter.equals(MDA), settings.getBoolean(CGA_FLICKER).orElse(false));
        applicationApi.getContextPool().register(VideoContext.class, video);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        if (!adapter.equals(CGA) && !adapter.equals(MDA)) {
            throw new PluginInitializationException(DISPLAY + ": must be CGA or MDA");
        }
        ContextPool contexts = applicationApi.getContextPool();
        video.attach((MemoryContext<Byte>) contexts.getOrThrow(MemoryContext.class));
        keyboard = contexts.get(XtKeyboardContext.class).orElse(null);
        outputFile = applicationApi.getRunMode().isAutomation() ? settings.getPath(OUTPUT_FILE).orElse(null) : null;
        video.reset();
    }

    @Override
    public void reset() {
        video.reset();
    }

    @Override
    public void destroy() {
        if (outputFile != null) {
            try {
                Files.writeString(outputFile, video.text());
            } catch (IOException e) {
                LOGGER.error("Cannot save the text of the screen to {}", outputFile, e);
            }
            outputFile = null;
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getRunMode() != RunMode.CLI_AUTO;
    }

    @Override
    public void showGUI() {
        if (!isGuiSupported()) {
            return;
        }
        String title = getDescriptor().getTitle() + " - " + adapter;
        if (!applicationApi.getRunMode().isGui()) {
            if (terminalWindow == null) {
                terminalWindow = new TerminalDisplayWindow(title, applicationApi.getGUI(), video, keyboard);
            }
            terminalWindow.show();
            return;
        }
        if (window == null) {
            window = new DisplayWindow(
                    title, applicationApi.getGUI(), video, keyboard,
                    settings.getBoolean(NO_ARTWORK).orElse(false), on -> settings.set(NO_ARTWORK, on)
            );
        }
        window.show();
    }
}
