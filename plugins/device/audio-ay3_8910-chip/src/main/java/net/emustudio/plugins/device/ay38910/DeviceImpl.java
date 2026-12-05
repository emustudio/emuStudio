/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.ay38910.gui.Ay38910Gui;
import net.emustudio.plugins.device.ay38910.gui.AyPortSettingsDialog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.LineUnavailableException;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

import static net.emustudio.plugins.device.ay38910.Ay38910Chip.DEFAULT_SAMPLE_RATE;

@SuppressWarnings("unused")
@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = "Audio AY-3-8910 Chip",
        description = "Emulates the General Instrument AY-3-8910 programmable sound generator. "
                + "The ZX Spectrum 48K + AY configuration uses it for three-channel sound. Guest programs control tones, noise, and envelopes through the chip's registers.",
        documentationUrl = "https://www.emustudio.net/documentation/user/zxspectrum48k/audio-ay3_8910-chip"
)
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private final boolean guiSupported;
    private final List<Integer> attachedPorts = new ArrayList<>();
    private Ay38910Chip chip;
    private Ay38910Gui gui;
    private Context8080 cpu;

    private AyPortSettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);

        this.guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        this.cpu = applicationApi.getContextPool().get(pluginID, Context8080.class);
        AyPortWiring wiring;
        try {
            wiring = AyPortWiring.load(settings);
        } catch (IllegalArgumentException e) {
            throw new PluginInitializationException("Invalid AY-3-8910 port wiring.", e);
        }
        chip = new Ay38910Chip(openAudio(), DEFAULT_SAMPLE_RATE, cpu::getCPUFrequency, wiring);
        IntPredicate reads = wiring::readsRegister;
        IntPredicate writes = wiring::acceptsWrite;
        try {
            for (int port = 0; port < 0x100; port++) {
                if (!wiring.decodesLowPort(port)) {
                    continue;
                }
                if (!cpu.attachDevice(port, chip, reads, writes)) {
                    throw new PluginInitializationException(
                            String.format("AY-3-8910 cannot be attached to CPU port 0x%02X.", port));
                }
                attachedPorts.add(port);
            }
            cpu.addPassedCyclesListener(chip);
        } catch (PluginInitializationException | RuntimeException e) {
            releaseChip();
            throw e;
        }
    }

    private AudioSink openAudio() throws PluginInitializationException {
        var path = settings.getString("audioFileName").map(Path::of);
        if (path.isPresent()) {
            try {
                OutputStream stream = new BufferedOutputStream(Files.newOutputStream(path.get()));
                return new AudioSink() {
                    @Override
                    public void accept(byte[] pcm, int length) {
                        try {
                            stream.write(pcm, 0, length);
                        } catch (IOException e) {
                            throw new UncheckedIOException("Cannot write AY audio " + path.get(), e);
                        }
                    }

                    @Override
                    public void close() {
                        try {
                            stream.close();
                        } catch (IOException e) {
                            throw new UncheckedIOException("Cannot close AY audio " + path.get(), e);
                        }
                    }
                };
            } catch (IOException e) {
                throw new PluginInitializationException("Cannot open AY audio output " + path.get(), e);
            }
        }
        if (!guiSupported) return AudioSink.NULL;
        try {
            return AudioSink.open(DEFAULT_SAMPLE_RATE, Ay38910Chip.CHANNELS);
        } catch (LineUnavailableException | IllegalArgumentException e) {
            LOGGER.warn("AY-3-8910 tone output is unavailable; continuing without sound", e);
            return AudioSink.NULL;
        }
    }

    @Override
    public void reset() {
        if (chip != null) {
            chip.reset();
        }
    }

    @Override
    public void destroy() {
        AyPortSettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        if (gui != null) {
            gui.destroy();
            gui = null;
        }
        releaseChip();
    }

    private void releaseChip() {
        if (chip != null) {
            cpu.removePassedCyclesListener(chip);
            attachedPorts.forEach(port -> cpu.detachDevice(port, chip));
            attachedPorts.clear();
            chip.close();
            chip = null;
        }
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiSupported) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new AyPortSettingsDialog(parent, settings, applicationApi.getDialogs(), applicationApi.getGUI());
        settingsDialog.setVisible(true);
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiSupported) {
            if (gui == null) {
                gui = new Ay38910Gui(parent, chip, applicationApi.getGUI());
            }
            gui.setVisible(true);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return guiSupported;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

}
