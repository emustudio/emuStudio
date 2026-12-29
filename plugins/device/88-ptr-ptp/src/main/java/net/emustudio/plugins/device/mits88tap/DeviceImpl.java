/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import net.emustudio.plugins.device.mits88tap.gui.TapeWindow;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Paper tape reader (PTR) and punch (PTP) of Altair 8800.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    static final String STATUS_PORT = "status_port";
    static final String DATA_PORT = "data_port";
    static final String INPUT_FILE = "input_file";
    static final String OUTPUT_FILE = "output_file";
    public static final String TAPE_DIRECTORY = "tape_directory";

    private final int statusPort;
    private final int dataPort;
    private final PaperTapeUnit tape;
    private final List<Integer> attachedPorts = new ArrayList<>();
    private Context8080 cpu;
    private TapeWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        statusPort = settings.getInt(STATUS_PORT).orElse(0x12);
        dataPort = settings.getInt(DATA_PORT).orElse(0x13);
        tape = new PaperTapeUnit(statusPort, dataPort);
        applicationApi.getContextPool().register(PaperTapeContext.class, tape);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        cpu = applicationApi.getContextPool().getOrThrow(Context8080.class);
        attach(statusPort);
        attach(dataPort);
        if (applicationApi.getRunMode().isAutomation()) {
            insertTapes();
        }
    }

    private void attach(int port) throws PluginInitializationException {
        if (port < 0 || port > 0xFF) {
            throw new PluginInitializationException("Port must be 0 - 255, but it is " + port);
        }
        if (!cpu.attachDevice(port, tape)) {
            throw new PluginInitializationException("PTR/PTP cannot use the port " + Numbers.formatHex(port, 8)
                    + ", another device uses it");
        }
        attachedPorts.add(port);
    }

    private void insertTapes() throws PluginInitializationException {
        try {
            Optional<Path> input = settings.getPath(INPUT_FILE);
            if (input.isPresent()) {
                tape.attachReader(input.get());
            }
            Optional<Path> output = settings.getPath(OUTPUT_FILE);
            if (output.isPresent()) {
                tape.attachPunch(output.get());
            }
        } catch (IOException e) {
            throw new PluginInitializationException("Cannot open a paper tape: " + e.getMessage(), e);
        }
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

    @Override
    public void reset() {
        tape.rewindReader();
    }

    @Override
    public void destroy() {
        if (cpu != null) {
            for (int port : attachedPorts) {
                cpu.detachDevice(port);
            }
            attachedPorts.clear();
        }
        tape.detachReader();
        tape.detachPunch();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return true;
    }

    @Override
    public void showGUI() {
        if (window == null) {
            window = new TapeWindow(getDescriptor().getTitle(), applicationApi, settings, tape);
        }
        window.show();
    }
}
