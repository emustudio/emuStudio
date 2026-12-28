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
package net.emustudio.plugins.device.adm3a;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * LSI ADM-3A terminal.
 * <p>
 * A serial board writes characters to the address {@value #DATA_ADDRESS}, and reads keys from it; 0 means that there
 * is no key. Reading the address {@value #STATUS_ADDRESS} returns the status of the input: {@value Input#STATUS_READY}
 * if a key is ready, {@value Input#STATUS_ENDED} if the input script ended, or 0 if the input waits for the user.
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
    static final String HALF_DUPLEX = "half_duplex";
    static final String FONT = "font";

    enum Font {
        ORIGINAL("adm-3a.ttf"),
        MODERN("terminal.ttf");

        private final String file;

        Font(String file) {
            this.file = file;
        }

        String getName() {
            return name().toLowerCase(Locale.ENGLISH);
        }

        URL getUrl() {
            return DeviceImpl.class.getResource(file);
        }

        static Font of(String name) {
            for (Font font : values()) {
                if (font.getName().equals(name)) {
                    return font;
                }
            }
            return ORIGINAL;
        }
    }

    private final Display display = new Display();
    private final AtomicBoolean waiting = new AtomicBoolean();
    private final RunStateListener flushWhenStopped = this::flushWhenStopped;
    private volatile boolean halfDuplex;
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
        halfDuplex = settings.getBoolean(HALF_DUPLEX).orElse(false);

        boolean automation = applicationApi.getRunMode().isAutomation();
        String inputSetting = fileSetting(INPUT_FILE);
        boolean inputFromConsole = automation && inputSetting.equals(CONSOLE);
        input = new Input(toFile(inputSetting), inputFromConsole, Input.DEFAULT_POLLS_BEFORE_TYPING, () -> setWaiting(false));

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
            Font font = Font.of(settings.getString(FONT).orElse(Font.ORIGINAL.getName()));
            window = applicationApi.getGUI().window(getDescriptor().getTitle());
            Toolbar toolbar = window.toolbar();
            toolbar.button("Clear screen", display::clear)
                    .icon(DeviceImpl.class.getResource("clear.png"))
                    .tooltip("Clears the screen; the input and the output do not change");
            toolbar.separator();
            toolbar.toggle("Half duplex")
                    .on(halfDuplex)
                    .tooltip("Typed keys are also shown on the screen")
                    .onChange(this::setHalfDuplex);
            TextScreen screen = window.textScreen(Display.COLUMNS, Display.ROWS).font(font.getUrl()).grow();
            toolbar.choice("Font", Arrays.asList(Font.values()))
                    .format(Font::getName)
                    .select(font)
                    .onChange(chosen -> {
                        screen.font(chosen.getUrl());
                        settings.set(FONT, chosen.getName());
                    });
            screen.onKey(this::keyChanged);
            window.onKey(this::keyChanged);
            Lamp lamp = window.row().lamp("Waiting for input")
                    .tooltip("The program waits for a key");
            lamp.on(waiting.get());
            waitingLamp = lamp;
            display.attach(screen);
        }
        window.show();
    }

    private boolean keyChanged(KeyEvent event) {
        int value = Input.toByte(event);
        Input current = input;
        if (value < 0 || current == null) {
            return false;
        }
        current.addKey((byte) value);
        if (halfDuplex) {
            display.write((byte) value);
        }
        return true;
    }

    private void setHalfDuplex(boolean on) {
        halfDuplex = on;
        settings.set(HALF_DUPLEX, on);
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
        }, "adm3a-terminal-input");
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
                    setWaiting(status != Input.STATUS_READY);
                    return (byte) status;
                default:
                    throw new IllegalArgumentException("The terminal has no address " + address);
            }
        }

        @Override
        public void write(int address, Byte value) {
            if (address == DATA_ADDRESS) {
                input.printed();
                display.write(value);
                Output current = output;
                if (current != null) {
                    current.write(value);
                }
            }
        }
    }
}
