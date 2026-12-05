/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.audio.SamplePlayer;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;

import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.UnsupportedAudioFileException;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = "Space Invaders display",
        description = "Emulates the Space Invaders arcade computer's video, controls, hardware shift register, and sound. "
                + "It draws the framebuffer from byte memory, sends raster interrupts to the 8080 CPU, and maps keyboard input to the cabinet controls.",
        documentationUrl = "https://www.emustudio.net/documentation/user/spaceinvaders/#open-and-use-the-device"
)
@SuppressWarnings("unused")
public final class DeviceImpl extends AbstractPlugin implements Device, SoundOutput {
    static final int SOUND_SAMPLE_RATE = 48_000;
    private static final System.Logger LOGGER = System.getLogger(DeviceImpl.class.getName());
    private final SamplePlayer<Sample> sound = new SamplePlayer<>(SOUND_SAMPLE_RATE);
    private final SpaceInvadersHardware hardware = new SpaceInvadersHardware(this);
    private final boolean guiSupported;
    private int scale;
    private boolean colorOverlay;
    private boolean soundEnabled;
    private Path soundSamplesDirectory;
    private Context8080 cpu;
    private int attachedPorts;
    private MemoryContext<Byte> memory;
    private FrameClock frameClock;
    private Path screenOutput;
    private AudioCapture audioCapture;
    private volatile DisplayWindow window;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        sound.setVolumePercent(25);
        readSettings();
    }

    private void readSettings() {
        scale = settings.getInt("scale").orElse(2);
        colorOverlay = settings.getBoolean("colorOverlay").orElse(true);
        soundEnabled = settings.getBoolean("soundEnabled").orElse(guiSupported);
        soundSamplesDirectory = Path.of(settings.getString("soundSamplesDirectory").orElse("examples/space-invaders/sounds"));
    }

    @Override
    public void initialize() throws PluginInitializationException {
        cpu = applicationApi.getContextPool().get(pluginID, Context8080.class);
        memory = applicationApi.getContextPool().getMemory(pluginID, Byte.class);
        if (memory.getSize() <= 0x3FFF) {
            throw new PluginInitializationException("Space Invaders requires byte memory through address 3FFFh");
        }
        for (int port = SpaceInvadersHardware.INPUT_1_PORT; port <= SpaceInvadersHardware.SOUND_2_PORT; port++) {
            if (!cpu.attachDevice(port, hardware)) {
                for (int cleanup = SpaceInvadersHardware.INPUT_1_PORT; cleanup < port; cleanup++) {
                    cpu.detachDevice(cleanup);
                }
                attachedPorts = 0;
                throw new PluginInitializationException(
                        String.format("Space Invaders cannot attach to CPU port %02Xh", port));
            }
            attachedPorts++;
        }
        if (soundEnabled) {
            openSoundSamples();
        }
        frameClock = new FrameClock(cpu, this::frameReady);
        frameClock.start();
    }

    private void frameReady() {
        DisplayWindow current = window;
        if (current != null) {
            current.frameReady();
        }
    }

    private void openSoundSamples() {
        sound.close();
        if (!Files.isDirectory(soundSamplesDirectory)) {
            LOGGER.log(System.Logger.Level.WARNING, "Space Invaders sound samples not found at {0}",
                    soundSamplesDirectory);
            return;
        }
        for (Sample sample : Sample.values()) {
            Path path = soundSamplesDirectory.resolve(sample.ordinal() + ".wav");
            if (!Files.isRegularFile(path)) {
                path = soundSamplesDirectory.resolve(sample.ordinal() + ".WAV");
            }
            try {
                sound.load(sample, path);
            } catch (IOException | UnsupportedAudioFileException | LineUnavailableException | IllegalArgumentException e) {
                LOGGER.log(System.Logger.Level.WARNING, "Could not load Space Invaders sound {0}: {1}", path, e.toString());
            }
        }
    }

    @Override
    public void play(Sample sample, boolean loop) {
        sound.play(sample, loop);
        if (audioCapture != null) audioCapture.play(sample, loop);
    }

    @Override
    public void stop(Sample sample) {
        sound.stop(sample);
        if (audioCapture != null) audioCapture.stop(sample);
    }

    @Override
    public void stopAll() {
        sound.stopAll();
        if (audioCapture != null) audioCapture.stopAll();
    }

    @Override
    public void reset() {
        hardware.reset();
    }

    @Override
    public CompletableFuture<Void> startAutomation() {
        try {
            var input = settings.getString("controlsFileName").map(Path::of);
            if (input.isPresent()) {
                for (String line : Files.readAllLines(input.get())) {
                    switch (line.strip()) {
                        case "COIN": hardware.setInput1(SpaceInvadersHardware.COIN, true); break;
                        case "START_1": hardware.setInput1(SpaceInvadersHardware.START_1, true); break;
                        case "START_2": hardware.setInput1(SpaceInvadersHardware.START_2, true); break;
                        case "FIRE": hardware.setInput1(SpaceInvadersHardware.FIRE, true); break;
                        case "LEFT": hardware.setInput1(SpaceInvadersHardware.LEFT, true); break;
                        case "RIGHT": hardware.setInput1(SpaceInvadersHardware.RIGHT, true); break;
                        case "TILT": hardware.setInput2(SpaceInvadersHardware.TILT, true); break;
                        case "": break;
                        default: throw new IOException("Unknown cabinet control '" + line + "' in " + input.get());
                    }
                }
            }
            var audioOutput = settings.getString("audioFileName").map(Path::of);
            if (audioOutput.isPresent()) {
                audioCapture = new AudioCapture(audioOutput.get(), soundSamplesDirectory, cpu::getCPUFrequency,
                        sound.getVolumePercent(), SOUND_SAMPLE_RATE);
                cpu.addPassedCyclesListener(audioCapture);
            }
            screenOutput = settings.getString("screenFileName").map(Path::of).orElse(null);
            return CompletableFuture.completedFuture(null);
        } catch (IOException | RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public void destroy() {
        SettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        if (frameClock != null) {
            frameClock.close();
            frameClock = null;
        }
        if (cpu != null) {
            for (int port = SpaceInvadersHardware.INPUT_1_PORT; port < SpaceInvadersHardware.INPUT_1_PORT + attachedPorts; port++) {
                cpu.detachDevice(port);
            }
            attachedPorts = 0;
        }
        sound.close();
        if (audioCapture != null) {
            cpu.removePassedCyclesListener(audioCapture);
            audioCapture.close();
        }
        if (window != null) {
            window.dispose();
            window = null;
        }
        if (screenOutput != null) {
            BufferedImage image = new BufferedImage(DisplayPanel.WIDTH, DisplayPanel.HEIGHT, BufferedImage.TYPE_INT_RGB);
            DisplayPanel.renderPixels(memory, colorOverlay, image);
            try (var output = Files.newOutputStream(screenOutput)) {
                if (!ImageIO.write(image, "png", output)) throw new IOException("PNG encoder unavailable");
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot write display capture " + screenOutput, e);
            }
        }
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiSupported) {
            if (window == null) {
                window = new DisplayWindow(parent, memory, hardware, scale, colorOverlay, sound,
                        applicationApi.getGUI(), applicationApi.getDialogs());
            }
            window.setVisible(true);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return guiSupported;
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiSupported) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(parent, settings, applicationApi.getDialogs(), applicationApi.getGUI(),
                this::applySettings);
        settingsDialog.setVisible(true);
    }

    private void applySettings() {
        boolean previousSoundEnabled = soundEnabled;
        Path previousDirectory = soundSamplesDirectory;
        readSettings();
        if (frameClock != null && (soundEnabled != previousSoundEnabled
                || !soundSamplesDirectory.equals(previousDirectory))) {
            if (soundEnabled) {
                openSoundSamples();
            } else {
                sound.close();
            }
        }
        if (window != null) {
            window.applySettings(scale, colorOverlay);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }
}
