/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.io.FileLoader;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.audiotapeplayer.gui.TapePlayerWindow;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.ThreadSafe;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Cassette player, connected to the EAR input of the ZX Spectrum.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    public static final String INPUT_FILE = "input_file";
    public static final String AUTOMATION_EVENTS = "automation_events";
    public static final String TAPE_DIRECTORY = "tape_directory";
    public static final String RECENT_DIRECTORIES = "recent_directories";

    private volatile ZxSpectrumBus bus;
    private volatile TapePlayer player;
    private volatile TapeAutomation automation;
    private volatile List<AutomationEvent> startupEvents = List.of();

    private TapePlayerWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        ContextPool contextPool = applicationApi.getContextPool();
        ZxSpectrumBus newBus = contextPool.getOrThrow(ZxSpectrumBus.class);
        DeviceContext<Byte> earLine = contextPool.getOrThrow(DeviceContext.class);
        if (applicationApi.getRunMode().isAutomation()) {
            startupEvents = loadStartupEvents();
        }

        player = new TapePlayer(level -> earLine.write(0, level), newBus::releaseTapeEarLine);
        automation = new TapeAutomation(player);
        bus = newBus;
        newBus.addPassedCyclesListener(player);
        newBus.addPassedCyclesListener(automation);
    }

    private List<AutomationEvent> loadStartupEvents() throws PluginInitializationException {
        List<AutomationEvent> events;
        try {
            events = AutomationEvent.parseAll(settings.getList(AUTOMATION_EVENTS, String.class).orElse(List.of()));
        } catch (IllegalArgumentException e) {
            throw new PluginInitializationException(AUTOMATION_EVENTS + ": " + e.getMessage(), e);
        }
        Optional<Path> inputFile = settings.getPath(INPUT_FILE);
        if (inputFile.isPresent()) {
            if (!events.isEmpty()) {
                throw new PluginInitializationException(
                        INPUT_FILE + ": cannot be used together with " + AUTOMATION_EVENTS);
            }
            events = List.of(
                    new AutomationEvent(AutomationEvent.Type.LOAD_TAPE, inputFile.get().toString()),
                    new AutomationEvent(AutomationEvent.Type.PLAY));
        }
        for (AutomationEvent event : events) {
            if (event.getType() == AutomationEvent.Type.LOAD_TAPE && !isReadableTape(event.getParameter())) {
                throw new PluginInitializationException(
                        (inputFile.isPresent() ? INPUT_FILE : AUTOMATION_EVENTS)
                                + ": cannot read TAP or TZX file " + event.getParameter()
                                + "; a relative path starts in directory media");
            }
        }
        return events;
    }

    /**
     * Finds a media file. A relative path starts in directory {@code media} of the emuStudio installation.
     *
     * @param path path from settings
     * @return the same path if it is absolute, otherwise the path in {@code media}
     */
    public static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    private static boolean isReadableTape(String file) {
        try {
            Path path = inMedia(Path.of(file));
            return Files.isRegularFile(path) && Files.isReadable(path)
                    && FileLoader.Format.fromPath(path).filter(FileLoader.Format::isTape).isPresent();
        } catch (InvalidPathException e) {
            return false;
        }
    }

    /**
     * Takes the tape out. Automation resets the computer before it starts the CPU, so the prepared steps begin here; they
     * continue when the CPU runs.
     */
    @Override
    public void reset() {
        if (bus == null) {
            return;
        }
        automation.stop();
        player.eject();
        if (!startupEvents.isEmpty()) {
            automation.play(startupEvents);
        }
    }

    @Override
    public void destroy() {
        ZxSpectrumBus current = bus;
        if (current == null) {
            return;
        }
        bus = null;
        current.removePassedCyclesListener(automation);
        current.removePassedCyclesListener(player);
        automation.stop();
        player.eject();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getRunMode().isGui();
    }

    @Override
    public void showGUI() {
        if (bus == null || !isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new TapePlayerWindow(getDescriptor().getTitle(), applicationApi, settings, player, automation);
        }
        window.show();
    }
}
