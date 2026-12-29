/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Toolbar;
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
 * The CPU writes characters to the terminal, and reads keys from it; 0 means that there is no key. The state of reading
 * tells whether a key is ready, or the input ended, or it waits for the user. The terminal has only one address, so it
 * ignores it.
 * <p>
 * Keys come from the keyboard, and the printed characters go to the screen. The input can be read from a file, and the
 * output copied to a file. If the file setting is {@value #CONSOLE}, the console is used in automation instead; otherwise
 * there is no file.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    static final String CONSOLE = "-";

    static final String INPUT_FILE = "input_file";
    static final String OUTPUT_FILE = "output_file";
    static final String COLUMNS = "columns";
    static final String ROWS = "rows";
    static final String WINDOW_TITLE = "window_title";
    static final String ENTER_KEY = "enter_key";
    static final String ENTER_CR = "CR";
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
        char enter = settings.getString(ENTER_KEY).filter(ENTER_CR::equals).isPresent() ? '\r' : '\n';
        input = new Input(toFile(inputSetting), inputFromConsole, enter, () -> setWaiting(false));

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
        display.reset();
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
            window = applicationApi.getGUI().window(settings.getString(WINDOW_TITLE).filter(title -> !title.isBlank())
                    .orElse(getDescriptor().getTitle()));
            TextScreen screen = window.textScreen(current.getColumns(), current.getRows()).grow();
            screen.onKey(keys::keyChanged);
            window.onKey(keys::keyChanged);
            Panel statusBar = window.row();
            Lamp lamp = statusBar.lamp("Waiting for input")
                    .tooltip("The program waits for a key");
            lamp.on(waiting.get());
            waitingLamp = lamp;
            Toolbar toolbar = statusBar.toolbar().grow();
            toolbar.space();
            toolbar.button("ASCII codes", () -> addCodes(keys))
                    .icon(DeviceImpl.class.getResource("icons/ascii.svg"))
                    .tooltip("Input characters by their ASCII codes");
            toolbar.button("End input", keys::end)
                    .icon(DeviceImpl.class.getResource("icons/end-input.svg"))
                    .tooltip("Ends the input until reset, for programs which read all of it");
            toolbar.button("Clear screen", current::clear)
                    .icon(DeviceImpl.class.getResource("icons/clear-screen.svg"))
                    .tooltip("Clears the screen; the input and the output do not change");
            current.attach(screen);
        }
        window.show();
    }

    private void addCodes(Input keys) {
        String title = "Input by ASCII codes";
        Dialogs dialogs = applicationApi.getDialogs();
        dialogs.readString("ASCII codes separated by spaces, e.g. 27 0x5B", title, "").ifPresent(codes -> {
            try {
                keys.addCodes(codes);
            } catch (IllegalArgumentException e) {
                dialogs.showError(e.getMessage(), title);
            }
        });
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
            return input.read();
        }

        @Override
        public ReadState getReadState(int address) {
            ReadState state = input.getReadState();
            setWaiting(state == ReadState.WAITING);
            return state;
        }

        @Override
        public void write(int address, Byte value) {
            display.write(value);
            Output current = output;
            if (current != null) {
                current.write(value);
            }
        }
    }
}
