/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.adm3a;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.KeyEvent;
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
import java.net.URL;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * LSI ADM-3A terminal.
 * <p>
 * A serial board writes characters to the terminal, and reads keys from it; 0 means that there is no key. The state of
 * reading tells whether a key is ready, or the input script ended, or the input waits for the user. The terminal has only
 * one address, so it ignores it.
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
    static final String HALF_DUPLEX = "half_duplex";
    static final String FONT = "font";
    static final String NO_ARTWORK = "no_artwork";

    private static final URL ARTWORK = Objects.requireNonNull(DeviceImpl.class.getResource("display.png"));
    private static final Area SCREEN_AREA = Area.rectangle(150, 170, 725, 530); // of the artwork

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
            boolean noArtwork = settings.getBoolean(NO_ARTWORK).orElse(false);
            window = applicationApi.getGUI().window(getDescriptor().getTitle());
            Image picture = window.image(ARTWORK).grow();
            showArtwork(picture, !noArtwork);
            TextScreen screen = picture.textScreen(SCREEN_AREA, Display.COLUMNS, Display.ROWS)
                    .font(font.getUrl());
            Panel statusBar = window.row();
            Lamp lamp = statusBar.lamp("Waiting for input")
                    .tooltip("The program waits for a key");
            lamp.on(waiting.get());
            waitingLamp = lamp;
            Toolbar toolbar = statusBar.toolbar().grow();
            toolbar.space();
            toolbar.button("Clear screen", display::clear)
                    .icon(DeviceImpl.class.getResource("icons/clear-screen.svg"))
                    .tooltip("Clears the screen; the input and the output do not change");
            toolbar.separator();
            toolbar.toggle("Half duplex")
                    .icon(DeviceImpl.class.getResource("icons/half-duplex.svg"))
                    .on(halfDuplex)
                    .tooltip("Typed keys are also shown on the screen")
                    .onChange(this::setHalfDuplex);
            toolbar.toggle("No artwork")
                    .icon(DeviceImpl.class.getResource("icons/no-artwork.svg"))
                    .on(noArtwork)
                    .tooltip("Shows only the text, without the picture of the terminal")
                    .onChange(on -> {
                        showArtwork(picture, !on);
                        settings.set(NO_ARTWORK, on);
                    });
            toolbar.choice("Font", Arrays.asList(Font.values()))
                    .icon(DeviceImpl.class.getResource("icons/font.svg"))
                    .format(Font::getName)
                    .select(font)
                    .onChange(chosen -> {
                        screen.font(chosen.getUrl());
                        settings.set(FONT, chosen.getName());
                    });
            screen.onKey(this::keyChanged);
            window.onKey(this::keyChanged);
            display.attach(screen);
        }
        window.show();
    }

    private static void showArtwork(Image picture, boolean visible) {
        if (visible) {
            picture.image(ARTWORK);
        } else {
            picture.noImage();
        }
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
            return input.read();
        }

        @Override
        public ReadState getReadState(int address) {
            ReadState state = input.getReadState();
            setWaiting(state != ReadState.READY);
            return state;
        }

        @Override
        public void write(int address, Byte value) {
            input.printed();
            display.write(value);
            Output current = output;
            if (current != null) {
                current.write(value);
            }
        }
    }
}
