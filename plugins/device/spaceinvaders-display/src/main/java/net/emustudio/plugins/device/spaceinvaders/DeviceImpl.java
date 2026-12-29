/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.io.audio.WavRecorder;
import net.emustudio.emulib.io.recording.RecordingSession;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.spaceinvaders.gui.CabinetWindow;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.sound.sampled.LineUnavailableException;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cabinet of Space Invaders without its CPU and memory: monitor, controls, shift register and sounds. The monitor follows
 * the cycles of the CPU and interrupts it twice in a frame.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    static final String COLOR_OVERLAY = "color_overlay";
    static final String SOUND_ENABLED = "sound_enabled";
    static final String SOUND_SAMPLES_DIRECTORY = "sound_samples_directory";
    static final String INPUT_FILE = "input_file";
    static final String AUDIO_FILE = "audio_file";
    static final String SCREEN_FILE = "screen_file";
    private static final Path DEFAULT_SOUND_SAMPLES_DIRECTORY = Path.of("space-invaders", "sounds");
    private static final double DEFAULT_FREQUENCY_KHZ = 1996.8;
    private static final long REDRAW_DELAY_MILLIS = 10;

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
    };

    private volatile Context8080 cpu; // null if the device is not initialized
    private volatile MemoryContext<Byte> memory;
    private volatile Screen screen;
    private volatile Mixer mixer;
    private volatile VideoRecorder recorder;
    private volatile CabinetPorts ports;
    private volatile FrameClock clock;
    private volatile ScheduledExecutorService scheduler;

    private CabinetWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        Context8080 newCpu = applicationApi.getContextPool().getOrThrow(Context8080.class);
        MemoryContext<Byte> newMemory = findMemory();
        Set<Control> controls = readControls();

        screen = new Screen(newMemory, settings.getBoolean(COLOR_OVERLAY).orElse(true));
        mixer = createMixer(newCpu);
        mixer.setSoundOn(settings.getBoolean(SOUND_ENABLED).orElse(true));
        recorder = new VideoRecorder(screen, mixer);
        ports = new CabinetPorts(mixer);
        controls.forEach(control -> ports.setPressed(control, true));
        clock = new FrameClock(newCpu::signalInterrupt, screen::nextFrame);
        try {
            attachPorts(newCpu);
        } catch (PluginInitializationException e) {
            mixer.close();
            throw e;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "spaceinvaders-display");
            thread.setDaemon(true);
            return thread;
        });
        memory = newMemory;
        cpu = newCpu;

        newCpu.addCPUListener(cpuListener);
        newMemory.addMemoryListener(memoryListener);
        newCpu.addPassedCyclesListener(cyclesListener);
    }

    @SuppressWarnings("unchecked")
    private MemoryContext<Byte> findMemory() throws PluginInitializationException {
        MemoryContext<?> found = applicationApi.getContextPool().getOrThrow(MemoryContext.class);
        if (found.getCellType() != Byte.class) {
            throw new PluginInitializationException("The display needs a memory with byte cells");
        }
        try {
            found.peek(Screen.MEMORY_END);
        } catch (IndexOutOfBoundsException e) {
            throw new PluginInitializationException("The display needs a memory of at least 4000h cells", e);
        }
        return (MemoryContext<Byte>) found;
    }

    private Set<Control> readControls() throws PluginInitializationException {
        Set<Control> controls = EnumSet.noneOf(Control.class);
        Optional<Path> file = settings.getPath(INPUT_FILE);
        if (file.isEmpty() || !applicationApi.getRunMode().isAutomation()) {
            return controls;
        }
        try {
            for (String line : Files.readAllLines(file.get())) {
                if (!line.isBlank()) {
                    controls.add(Control.valueOf(line.strip()));
                }
            }
        } catch (IOException e) {
            throw new PluginInitializationException(INPUT_FILE + ": cannot read " + file.get(), e);
        } catch (IllegalArgumentException e) {
            throw new PluginInitializationException(
                    INPUT_FILE + ": each line of " + file.get() + " must be one of " + EnumSet.allOf(Control.class), e);
        }
        return controls;
    }

    private Mixer createMixer(Context8080 cpu) throws PluginInitializationException {
        AudioSink output = openAudio();
        Map<Sound, short[]> samples = output == AudioSink.NULL && !isGuiSupported()
                ? Map.of()
                : SoundSamples.load(inMedia(
                        settings.getPath(SOUND_SAMPLES_DIRECTORY).orElse(DEFAULT_SOUND_SAMPLES_DIRECTORY)));
        return new Mixer(output, samples, () -> getFrequencyHz(cpu));
    }

    // A relative path starts in directory "media" of the emuStudio installation
    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    private AudioSink openAudio() throws PluginInitializationException {
        Optional<Path> file = settings.getPath(AUDIO_FILE);
        try {
            if (file.isPresent()) {
                return new WavRecorder(file.get(), Mixer.SAMPLE_RATE, Mixer.CHANNELS);
            }
            return isGuiSupported() ? AudioSink.open(Mixer.SAMPLE_RATE, Mixer.CHANNELS) : AudioSink.NULL;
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

    private static double getFrequencyHz(Context8080 cpu) {
        double frequencyKHz = cpu.getTargetFrequencyKHz();
        return 1000 * (Double.isFinite(frequencyKHz) && frequencyKHz > 0 ? frequencyKHz : DEFAULT_FREQUENCY_KHZ);
    }

    private void attachPorts(Context8080 cpu) throws PluginInitializationException {
        for (int port = CabinetPorts.FIRST_PORT; port <= CabinetPorts.LAST_PORT; port++) {
            if (!cpu.attachDevice(port, ports)) {
                detachPorts(cpu, port - 1);
                throw new PluginInitializationException("The display cannot be attached to CPU port " + port
                        + ", because another device uses it");
            }
        }
    }

    private static void detachPorts(Context8080 cpu, int last) {
        for (int port = CabinetPorts.FIRST_PORT; port <= last; port++) {
            cpu.detachDevice(port);
        }
    }

    @Override
    public void reset() {
        if (cpu != null) {
            ports.reset();
            clock.reset();
            requestRedraw();
        }
    }

    @Override
    public void destroy() {
        Context8080 current = cpu;
        if (current == null) {
            return;
        }
        cpu = null;
        current.removePassedCyclesListener(cyclesListener);
        memory.removeMemoryListener(memoryListener);
        current.removeCPUListener(cpuListener);
        detachPorts(current, CabinetPorts.LAST_PORT);
        scheduler.shutdownNow();
        screen.attach(null);
        discardRecording();
        mixer.close();
        settings.getPath(SCREEN_FILE).ifPresent(this::saveScreen);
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

    private void saveScreen(Path file) {
        BufferedImage image = new BufferedImage(Screen.WIDTH, Screen.HEIGHT, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, Screen.WIDTH, Screen.HEIGHT, screen.render(), 0, Screen.WIDTH);
        try {
            ImageIO.write(image, "png", file.toFile());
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
        return applicationApi.getRunMode() != RunMode.CLI_AUTO;
    }

    @Override
    public void showGUI() {
        if (cpu == null || !isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new CabinetWindow(
                    getDescriptor().getTitle(), applicationApi, screen, ports, mixer, recorder,
                    soundOn -> settings.set(SOUND_ENABLED, soundOn));
        }
        window.show();
    }

    private void passedCycles(long cycles) {
        mixer.passedCycles(cycles);
        clock.passedCycles(cycles);
    }

    private void memoryChanged(int from, int to) {
        Context8080 current = cpu;
        if (current != null && to >= Screen.MEMORY_START && from <= Screen.MEMORY_END
                && current.getRunState() != CPU.RunState.STATE_RUNNING) {
            requestRedraw();
        }
    }

    private void requestRedraw() {
        if (cpu == null || !screen.isAttached() || !redrawPending.compareAndSet(false, true)) {
            return;
        }
        try {
            scheduler.schedule(() -> {
                redrawPending.set(false);
                screen.redraw();
            }, REDRAW_DELAY_MILLIS, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            redrawPending.set(false);
        }
    }
}
