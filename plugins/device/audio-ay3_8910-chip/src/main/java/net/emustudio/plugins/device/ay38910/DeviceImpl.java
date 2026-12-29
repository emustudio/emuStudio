/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.io.audio.WavRecorder;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.ay38910.gui.SoundWindow;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.LineUnavailableException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Sound generator AY-3-8910, connected to the bus of the ZX Spectrum.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    public static final String AUDIO_FILE = "audio_file";
    public static final String IO_PORT_A_INPUT = "io_port_a_input";
    private static final double DEFAULT_FREQUENCY_KHZ = 3500;
    private static final int LOW_BYTES = 256;

    private volatile ZxSpectrumBus bus;
    private volatile PortWiring wiring;
    private volatile Ay38910Chip chip;

    private SoundWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ZxSpectrumBus newBus = applicationApi.getContextPool().getOrThrow(ZxSpectrumBus.class);
        PortWiring newWiring = PortWiring.load(settings, newBus.getProfile());
        int ioPortAInput = settings.getInt(IO_PORT_A_INPUT).orElse(Ay38910Chip.NO_INPUT);
        if (ioPortAInput != Ay38910Chip.NO_INPUT && (ioPortAInput & 0xFF) != ioPortAInput) {
            throw new PluginInitializationException(IO_PORT_A_INPUT + ": must be 0 - 255");
        }
        Ay38910Chip newChip = new Ay38910Chip(openAudio(), () -> getFrequencyHz(newBus), newWiring, ioPortAInput);
        wiring = newWiring;
        chip = newChip;
        bus = newBus;

        for (int port = 0; port < LOW_BYTES; port++) {
            if (newWiring.usesLowByte(port)) {
                newBus.attachDevice(port, newChip);
            }
        }
        newBus.addPassedCyclesListener(newChip);
    }

    private AudioSink openAudio() throws PluginInitializationException {
        Optional<Path> file = settings.getPath(AUDIO_FILE);
        try {
            if (file.isPresent()) {
                return new WavRecorder(file.get(), Ay38910Chip.SAMPLE_RATE, Ay38910Chip.CHANNELS);
            }
            return isGuiSupported() ? AudioSink.open(Ay38910Chip.SAMPLE_RATE, Ay38910Chip.CHANNELS) : AudioSink.NULL;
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
            chip.reset();
        }
    }

    @Override
    public void destroy() {
        ZxSpectrumBus current = bus;
        if (current == null) {
            return;
        }
        bus = null;
        current.removePassedCyclesListener(chip);
        for (int port = 0; port < LOW_BYTES; port++) {
            if (wiring.usesLowByte(port)) {
                current.detachDevice(port, chip);
            }
        }
        chip.close();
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
        if (bus == null || !isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new SoundWindow(getDescriptor().getTitle(), applicationApi.getGUI(), chip);
        }
        window.show();
    }
}
