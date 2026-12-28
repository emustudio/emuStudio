/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * VT100 terminal.
 * <p>
 * The CPU writes characters to the address {@value #DATA_ADDRESS}, and reads keys from it; 0 means that there is no key.
 * Reading the address {@value #STATUS_ADDRESS} returns the status of the input: {@value Input#STATUS_READY} if a key is
 * ready, {@value Input#STATUS_ENDED} if the input ended, or 0 if the input waits for the user.
 * <p>
 * Keys come from the keyboard, and the printed characters go to the screen. The input can be read from a file, and the
 * output copied to a file. If the file setting is {@value #CONSOLE}, the console is used in automation instead; otherwise
 * there is no file.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    static final int DATA_ADDRESS = 0;
    static final int STATUS_ADDRESS = 1;
    static final String CONSOLE = "-";

    static final String INPUT_FILE = "input_file";
    static final String OUTPUT_FILE = "output_file";
    static final String COLUMNS = "columns";
    static final String ROWS = "rows";
    private static final int DEFAULT_COLUMNS = 80;
    private static final int DEFAULT_ROWS = 24;

    private final AtomicBoolean waiting = new AtomicBoolean();
    private final RunStateListener flushWhenStopped = this::flushWhenStopped;
    private volatile Display display;
    private volatile Input input;
    private volatile Output output; // null if only the screen shows the output
    private volatile InputStream console;
    private volatile Thread consoleReader;
    private volatile Lamp waitingLamp;
    private Window window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(DeviceContext.class, new Port());
    }

    @Override
    public void initialize() throws PluginInitializationException {
        int columns = settings.getInt(COLUMNS).orElse(DEFAULT_COLUMNS);
        int rows = settings.getInt(ROWS).orElse(DEFAULT_ROWS);
        if (columns < 1 || rows < 1) {
            throw new PluginInitializationException("The terminal needs at least 1 column and 1 row, not " + columns + "x" + rows);
        }
        display = new Display(columns, rows);

        boolean automation = applicationApi.getRunMode().isAutomation();
        String inputSetting = fileSetting(INPUT_FILE);
        boolean inputFromConsole = automation && inputSetting.equals(CONSOLE);
        input = new Input(toFile(inputSetting), inputFromConsole, () -> setWaiting(false));

        String outputSetting = fileSetting(OUTPUT_FILE);
        if (automation && outputSetting.equals(CONSOLE)) {
            output = new Output(applicationApi.getConsole().out());
        } else {
            Path outputFile = toFile(outputSetting);
            output = (outputFile == null) ? null : new Output(outputFile);
        }

        resetInputOutput();
        if (inputFromConsole) {
            startConsoleReader();
        }
        applicationApi.getMachineControl().addRunStateListener(flushWhenStopped);
    }

    @Override
    public void reset() {
        resetInputOutput();
        display.clear();
    }

    @Override
    public void destroy() {
        applicationApi.getMachineControl().removeRunStateListener(flushWhenStopped);
        Thread reader = consoleReader;
        if (reader != null) {
            reader.interrupt();
            try {
                console.close();
            } catch (IOException e) {
                LOGGER.warn("Cannot close the console", e);
            }
        }
        Output current = output;
        if (current != null) {
            current.close();
        }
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
            Display current = display;
            Input keys = input;
            window = applicationApi.getGUI().window(getDescriptor().getTitle());
            window.toolbar()
                    .button("Clear screen", current::clear)
                    .tooltip("Clears the screen; the input and the output do not change");
            TextScreen screen = window.textScreen(current.getColumns(), current.getRows()).grow();
            screen.onKey(keys::keyChanged);
            window.onKey(keys::keyChanged);
            Lamp lamp = window.row().lamp("Waiting for input")
                    .tooltip("The program waits for a key. Ctrl+D ends the input until reset.");
            lamp.on(waiting.get());
            waitingLamp = lamp;
            current.attach(screen);
        }
        window.show();
    }

    private String fileSetting(String name) {
        return settings.getPath(name).map(Path::toString).orElse(CONSOLE).trim();
    }

    private static Path toFile(String setting) {
        return (setting.isEmpty() || setting.equals(CONSOLE)) ? null : Path.of(setting);
    }

    private void resetInputOutput() {
        setWaiting(false);
        try {
            input.reset();
        } catch (IOException e) {
            LOGGER.error("Cannot read the input file; the input is empty", e);
        }
        Output current = output;
        if (current != null) {
            current.reset();
        }
    }

    private void startConsoleReader() {
        InputStream stream = applicationApi.getConsole().in();
        Input current = input;
        console = stream;
        Thread reader = new Thread(() -> {
            try {
                current.readConsole(stream);
            } catch (IOException e) {
                LOGGER.error("Cannot read the console", e);
            }
        }, "vt100-terminal-input");
        reader.setDaemon(true);
        consoleReader = reader;
        reader.start();
    }

    private void flushWhenStopped(CPU.RunState state) {
        Output current = output;
        if (state != CPU.RunState.STATE_RUNNING && current != null) {
            current.flush();
        }
    }

    private void setWaiting(boolean nowWaiting) {
        if (waiting.compareAndSet(!nowWaiting, nowWaiting)) {
            Lamp lamp = waitingLamp;
            if (lamp != null) {
                lamp.on(nowWaiting);
            }
            Output current = output;
            if (nowWaiting && current != null) {
                current.flush();
            }
        }
    }

    private final class Port implements DeviceContext<Byte> {

        @Override
        public Class<Byte> getDataType() {
            return Byte.class;
        }

        @Override
        public boolean canRead() {
            return true;
        }

        @Override
        public boolean canWrite() {
            return true;
        }

        @Override
        public Byte read(int address) {
            switch (address) {
                case DATA_ADDRESS:
                    return input.read();
                case STATUS_ADDRESS:
                    int status = input.getStatus();
                    setWaiting(status == 0);
                    return (byte) status;
                default:
                    throw new IllegalArgumentException("The terminal has no address " + address);
            }
        }

        @Override
        public void write(int address, Byte value) {
            if (address == DATA_ADDRESS) {
                display.write(value);
                Output current = output;
                if (current != null) {
                    current.write(value);
                }
            }
        }
    }
}
