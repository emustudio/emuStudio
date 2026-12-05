/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcspeaker;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;

import javax.sound.sampled.LineUnavailableException;
import javax.swing.*;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = DeviceImpl.NAME,
        description = "Renders the PC speaker input as PCM audio.")
public final class DeviceImpl extends AbstractPlugin implements Device, SpeakerContext {
    static final String NAME = "PC Speaker";

    @Override
    public String getName() {
        return NAME;
    }

    private static final int SAMPLE_RATE = 48000;
    private static final int PEAK_SAMPLE = 2600;
    private static final int MAX_VOLUME = 100;
    private final byte[] audio = new byte[512];
    private AudioSink sink = AudioSink.NULL;
    private long clockHz = 4773000, phase;
    private int at;
    private volatile int volumePercent;
    private DialogBase volumeDialog;
    private DialogBase settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        volumePercent = Math.max(0, Math.min(MAX_VOLUME, settings.getInt("volumePercent").orElse(MAX_VOLUME)));
        api.getContextPool().register(id, this, SpeakerContext.class);
    }

    @Override
    public void initialize() {
        if (settings.getBoolean("enabled").orElse(true) && applicationApi.getGUI() != null) {
            try {
                sink = AudioSink.open(SAMPLE_RATE, 1);
            } catch (LineUnavailableException | IllegalArgumentException error) {
                System.getLogger(DeviceImpl.class.getName()).log(System.Logger.Level.WARNING, "PC speaker audio output is unavailable");
            }
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getGUI() != null;
    }

    @Override
    public boolean isShowSettingsSupported() {
        return isGuiSupported();
    }

    @Override
    public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        if (volumeDialog == null || !volumeDialog.isDisplayable()) {
            volumeDialog = createVolumeDialog(parent);
        }
        volumeDialog.setVisible(true);
    }

    private DialogBase createVolumeDialog(JFrame parent) {
        var gui = applicationApi.getGUI();
        return new DialogBase(parent, NAME, false) {
            {
                buildContent();
            }

            @Override
            protected JComponent initializeComponents() {
                JPanel panel = gui.panel("insets dialog, wrap 3", "[][grow,fill][]", "");
                panel.add(gui.label("Host audio output"));
                panel.add(gui.labelBold(sink == AudioSink.NULL ? "Off" : "On"), "span 2");
                JSlider volume = new JSlider(0, MAX_VOLUME, volumePercent);
                JLabel volumeLabel = gui.label("Volume");
                volumeLabel.setLabelFor(volume);
                JLabel percent = gui.labelBold(volumePercent + "%");
                volume.addChangeListener(event -> {
                    int selectedVolume = volume.getValue();
                    volumePercent = selectedVolume;
                    percent.setText(selectedVolume + "%");
                    if (!volume.getValueIsAdjusting()) settings.set("volumePercent", selectedVolume);
                });
                panel.add(volumeLabel);
                panel.add(volume, "growx");
                panel.add(percent);
                JButton close = gui.button("Close");
                close.addActionListener(event -> dispose());
                getRootPane().setDefaultButton(close);
                panel.add(close, "span, align right, gaptop 8");
                return panel;
            }
        };
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        if (settingsDialog == null || !settingsDialog.isDisplayable()) {
            settingsDialog = createSettingsDialog(parent);
        }
        settingsDialog.setVisible(true);
    }

    private DialogBase createSettingsDialog(JFrame parent) {
        var gui = applicationApi.getGUI();
        return new DialogBase(parent, NAME + " settings", false) {
            {
                buildContent();
            }

            @Override
            protected JComponent initializeComponents() {
                JPanel panel = gui.panel("insets dialog, wrap", "[180lp,grow]", "");
                JCheckBox enabled = new JCheckBox("Enabled", settings.getBoolean("enabled").orElse(true));
                panel.add(enabled);
                JButton save = gui.buttonMakePrimary(gui.button("Save"));
                save.addActionListener(event -> {
                    settings.set("enabled", enabled.isSelected());
                    dispose();
                });
                getRootPane().setDefaultButton(save);
                panel.add(save, "align right, gaptop 8");
                return panel;
            }
        };
    }

    @Override
    public void setClockKhz(int frequencyKhz) {
        clockHz = frequencyKhz * 1000L;
    }

    @Override
    public void advance(int cycles, boolean enabled, boolean level) {
        if (sink == AudioSink.NULL) return;
        int amplitude = PEAK_SAMPLE * volumePercent / MAX_VOLUME;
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
        if (volumeDialog != null) volumeDialog.dispose();
        if (settingsDialog != null) settingsDialog.dispose();
        volumeDialog = null;
        settingsDialog = null;
        AudioSink closing = sink;
        sink = AudioSink.NULL;
        closing.close();
    }
}
