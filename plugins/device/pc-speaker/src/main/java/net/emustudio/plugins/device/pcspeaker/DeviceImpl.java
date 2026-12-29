/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcspeaker;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.LineUnavailableException;

public final class DeviceImpl extends AbstractPlugin implements Device, SpeakerContext {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);
    static final String VOLUME = "volume";
    private static final int SAMPLE_RATE = 48000;
    private static final int PEAK_SAMPLE = 2600;
    private static final int MAX_VOLUME = 100;

    private final byte[] audio = new byte[512];
    AudioSink sink = AudioSink.NULL;
    private long clockHz = 4773000, phase;
    private int at;
    private volatile int volume; // in percent
    private Window window; // UI thread only

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        volume = Math.max(0, Math.min(MAX_VOLUME, settings.getInt(VOLUME).orElse(MAX_VOLUME)));
        api.getContextPool().register(SpeakerContext.class, this);
    }

    @Override
    public void initialize() {
        if (!isGuiSupported()) return;
        try {
            sink = AudioSink.open(SAMPLE_RATE, 1);
        } catch (LineUnavailableException | IllegalArgumentException error) {
            LOGGER.warn("There is no sound, because no audio device can be opened", error);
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
        if (!isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = applicationApi.getGUI().window(getDescriptor().getTitle());
            if (sink == AudioSink.NULL) {
                window.label("No audio device can be opened");
            }
            window.slider("Volume", 0, MAX_VOLUME).value(volume).onChange(this::setVolume);
        }
        window.show();
    }

    private void setVolume(int volume) {
        this.volume = volume;
        settings.set(VOLUME, volume);
    }

    @Override
    public void setClockKhz(int frequencyKhz) {
        clockHz = frequencyKhz * 1000L;
    }

    @Override
    public void advance(int cycles, boolean enabled, boolean level) {
        if (sink == AudioSink.NULL) return;
        int amplitude = PEAK_SAMPLE * volume / MAX_VOLUME;
        int sample = enabled ? (level ? amplitude : -amplitude) : 0;
        phase += cycles * SAMPLE_RATE;
        while (phase >= clockHz) {
            phase -= clockHz;
            audio[at++] = (byte) sample;
            audio[at++] = (byte) (sample >> 8);
            if (at == audio.length) {
                sink.accept(audio, at);
                at = 0;
            }
        }
    }

    @Override
    public void reset() {
        phase = at = 0;
        sink.flushAudio();
    }

    @Override
    public void destroy() {
        AudioSink closing = sink;
        sink = AudioSink.NULL;
        closing.close();
    }
}
