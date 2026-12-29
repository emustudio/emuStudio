/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.io.audio.WavRecorder;
import net.emustudio.emulib.io.recording.RecordingSession;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.emustudio.plugins.device.zxspectrum.ula.gui.UlaWindow;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.LineUnavailableException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ULA of the ZX Spectrum: draws the picture, plays the speaker, reads the keyboard and the tape, and interrupts the CPU
 * at the start of each frame. It follows the cycles which the bus counts.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    public static final String BORDER_SIZE = "border_size";
    public static final String KEYBOARD_TRANSPARENCY = "keyboard_transparency";
    public static final String AUDIO_FILE = "audio_file";
    public static final String SCREEN_FILE = "screen_file";
    public static final int DEFAULT_BORDER_SIZE = 32;
    static final int SCREEN_FILE_SIZE = 6912;
    private static final int SCREEN_START = 0x4000;
    private static final int SCREENS_END = 0x7FFF; // Timex has the second screen at 6000h
    private static final double DEFAULT_FREQUENCY_KHZ = 3500;
    private static final long REDRAW_DELAY_MILLIS = 10;
    private static final long MIN_DRAW_NANOS = 15_000_000;
    private static final byte[] EMPTY_BUS = new byte[0];

    private final Keyboard keyboard = new Keyboard();
    private final AtomicBoolean redrawPending = new AtomicBoolean();
    private final PassedCyclesListener cyclesListener = this::passedCycles;
    private final MemoryListener memoryListener = this::memoryChanged;
    private final CPUListener cpuListener = new CPUListener() {
        @Override
        public void runStateChanged(CPU.RunState state) {
            if (state != CPU.RunState.STATE_RUNNING) {
                requestRedraw();
            }
        }

        @Override
        public void internalStateChanged() {
            requestRedraw();
        }
    };

    private volatile ZxSpectrumBus bus;
    private volatile Screen screen;
    private volatile Joystick joystick;
    private volatile Beeper beeper;
    private volatile VideoRecorder recorder;
    private volatile Port port;
    private volatile ScheduledExecutorService scheduler;
    private long lastDrawNanos; // emulation thread only
    private boolean interrupting; // emulation thread only

    private UlaWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ZxSpectrumBus newBus = applicationApi.getContextPool().getOrThrow(ZxSpectrumBus.class);
        try {
            screen = new Screen(newBus, settings.getInt(BORDER_SIZE).orElse(DEFAULT_BORDER_SIZE));
        } catch (IllegalArgumentException e) {
            throw new PluginInitializationException(BORDER_SIZE + ": " + e.getMessage(), e);
        }
        int transparency = getTransparency();
        if (transparency < 0 || transparency > KeyboardOverlay.MAX_TRANSPARENCY) {
            throw new PluginInitializationException(
                    KEYBOARD_TRANSPARENCY + ": must be from 0 to " + KeyboardOverlay.MAX_TRANSPARENCY);
        }
        joystick = new Joystick(newBus);
        beeper = new Beeper(newBus.getProfile(), openAudio(), () -> getFrequencyHz(newBus));
        recorder = new VideoRecorder(newBus.getProfile(), screen, beeper);
        port = new Port(newBus, keyboard, joystick, screen, beeper);
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "zxspectrum-ula");
            thread.setDaemon(true);
            return thread;
        });
        bus = newBus;

        port.attach();
        newBus.addCPUListener(cpuListener);
        newBus.addMemoryListener(memoryListener);
        newBus.addPassedCyclesListener(cyclesListener);
    }

    private int getTransparency() {
        return settings.getInt(KEYBOARD_TRANSPARENCY).orElse(KeyboardOverlay.DEFAULT_TRANSPARENCY);
    }

    private AudioSink openAudio() throws PluginInitializationException {
        Optional<Path> file = settings.getPath(AUDIO_FILE);
        try {
            if (file.isPresent()) {
                return new WavRecorder(file.get(), Beeper.SAMPLE_RATE, Beeper.CHANNELS);
            }
            return isGuiSupported() ? AudioSink.open(Beeper.SAMPLE_RATE, Beeper.CHANNELS) : AudioSink.NULL;
        } catch (IOException e) {
            fileFailed(new PluginInitializationException("Cannot write audio file " + file.get(), e));
            return AudioSink.NULL;
        } catch (LineUnavailableException e) {
            LOGGER.warn("There is no sound, because no audio device can be opened", e);
            return AudioSink.NULL;
        }
    }

    // Without a file the plugin still works, but nobody would see the message in automation
    private void fileFailed(PluginInitializationException e) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw e;
        }
        LOGGER.warn(e.getMessage(), e);
        applicationApi.getDialogs().showError(e.getMessage(), getDescriptor().getTitle());
    }

    private static double getFrequencyHz(ZxSpectrumBus bus) {
        double frequencyKHz = bus.getTargetFrequencyKHz();
        return 1000 * (Double.isFinite(frequencyKHz) && frequencyKHz > 0 ? frequencyKHz : DEFAULT_FREQUENCY_KHZ);
    }

    @Override
    public void reset() {
        if (bus != null) {
            port.reset();
            beeper.reset();
            screen.reset();
            requestRedraw();
        }
    }

    @Override
    public void destroy() {
        ZxSpectrumBus current = bus;
        if (current == null) {
            return;
        }
        bus = null;
        current.removePassedCyclesListener(cyclesListener);
        current.removeMemoryListener(memoryListener);
        current.removeCPUListener(cpuListener);
        port.detach();
        scheduler.shutdownNow();
        screen.attach(null);
        discardRecording();
        beeper.close();
        settings.getPath(SCREEN_FILE).ifPresent(file -> saveScreen(current, file));
    }

    private void discardRecording() {
        RecordingSession session = recorder.stop();
        if (session != null) {
            try {
                session.close();
            } catch (IOException e) {
                LOGGER.error("Cannot discard the recorded video", e);
            }
        }
    }

    private static void saveScreen(ZxSpectrumBus bus, Path file) {
        byte[] content = new byte[SCREEN_FILE_SIZE];
        for (int i = 0; i < content.length; i++) {
            content[i] = bus.readScreenMemory(SCREEN_START + i);
        }
        try {
            Files.write(file, content);
        } catch (IOException e) {
            LOGGER.error("Cannot write screen file {}", file, e);
        }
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
        ZxSpectrumBus current = bus;
        if (current == null || !isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new UlaWindow(getDescriptor().getTitle(), applicationApi, current.getProfile(), screen, keyboard,
                    joystick, current.getJoystickKeys(), beeper, recorder, getTransparency(),
                    percent -> settings.set(KEYBOARD_TRANSPARENCY, percent));
        }
        window.show();
    }

    Screen getScreen() {
        return screen;
    }

    private void passedCycles(long cycles) {
        ZxSpectrumBus current = bus;
        if (current == null) {
            return;
        }
        ModelProfile profile = current.getProfile();
        int screenCycle = current.getScreenCycle();
        beeper.setTape(current.isTapeEarHigh());
        beeper.passedCycles(cycles);
        screen.passedCycles(screenCycle, cycles);
        if (current.getFrameCycle() < cycles) {
            nextFrame();
        }
        // The CPU loses an interrupt if interrupts are disabled, so it is signalled again until the pulse ends
        if (screenCycle < profile.interruptTstates && port.isInterruptEnabled()) {
            current.signalInterrupt(EMPTY_BUS);
            interrupting = true;
        } else if (interrupting) {
            current.cancelInterrupt();
            interrupting = false;
        }
    }

    private void nextFrame() {
        keyboard.nextFrame();
        screen.nextFrame();
        if (screen.isAttached()) {
            long now = System.nanoTime();
            if (now - lastDrawNanos >= MIN_DRAW_NANOS) {
                lastDrawNanos = now;
                screen.show();
            } else {
                requestRedraw();
            }
        }
    }

    private void memoryChanged(int from, int to) {
        ZxSpectrumBus current = bus;
        if (current != null && screen.isAttached() && to >= SCREEN_START && from <= SCREENS_END
                && current.getRunState() != CPU.RunState.STATE_RUNNING) {
            requestRedraw();
        }
    }

    private void requestRedraw() {
        ZxSpectrumBus current = bus;
        if (current == null || !screen.isAttached() || !redrawPending.compareAndSet(false, true)) {
            return;
        }
        try {
            scheduler.schedule(() -> {
                redrawPending.set(false);
                if (current.getRunState() == CPU.RunState.STATE_RUNNING) {
                    screen.show();
                } else {
                    screen.redraw();
                }
            }, REDRAW_DELAY_MILLIS, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            redrawPending.set(false);
        }
    }
}
