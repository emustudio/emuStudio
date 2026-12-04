/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcspeaker;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.audio.AudioSink;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;

import javax.sound.sampled.LineUnavailableException;
import javax.swing.*;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "PC speaker",
        description = "Renders the PC speaker input as PCM audio.")
public final class DeviceImpl extends AbstractPlugin implements Device, SpeakerContext {
    private static final int SAMPLE_RATE = 48000;
    private final byte[] audio = new byte[512];
    private AudioSink sink = AudioSink.NULL;
    private long clockHz = 4773000, phase;
    private int at;
    private boolean level;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, this, SpeakerContext.class);
        api.getContextPool().register(id, this, DeviceContext.class);
    }

    @Override public void initialize() {
        if (settings.getBoolean("enabled").orElse(true) && applicationApi.getGUI() != null) {
            try { sink = AudioSink.open(SAMPLE_RATE, 1); }
            catch (LineUnavailableException | IllegalArgumentException error) {
                System.getLogger(DeviceImpl.class.getName()).log(System.Logger.Level.WARNING, "PC speaker audio output is unavailable");
            }
        }
    }

    @Override public boolean isAutomationSupported() { return true; }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }

    @Override public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        var gui = applicationApi.getGUI();
        new DialogBase(parent, "PC speaker", true) {
            { buildContent(); }

            @Override protected JComponent initializeComponents() {
                JPanel panel = gui.panel("insets dialog, wrap 2", "[grow][]", "");
                panel.add(gui.label("Host audio output"));
                panel.add(gui.labelBold(sink == AudioSink.NULL ? "Off" : "On"));
                JButton settingsButton = gui.button("Settings...");
                settingsButton.addActionListener(event -> {
                    dispose();
                    showSettings(parent);
                });
                JButton close = gui.button("Close");
                close.addActionListener(event -> dispose());
                getRootPane().setDefaultButton(close);
                panel.add(settingsButton, "span, split 2, align right, gaptop 8");
                panel.add(close);
                return panel;
            }
        }.setVisible(true);
    }

    @Override public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        var gui = applicationApi.getGUI();
        new DialogBase(parent, "PC speaker settings", true) {
            { buildContent(); }

            @Override protected JComponent initializeComponents() {
                JPanel panel = gui.panel("insets dialog, wrap", "[grow]", "");
                JCheckBox enabled = new JCheckBox("Play PC speaker audio", settings.getBoolean("enabled").orElse(true));
                panel.add(enabled);
                panel.add(gui.label("Reopen the computer to apply changes."), "gaptop 6");
                JButton cancel = gui.button("Cancel");
                cancel.addActionListener(event -> dispose());
                JButton save = gui.buttonMakePrimary(gui.button("Save"));
                save.addActionListener(event -> {
                    settings.set("enabled", enabled.isSelected());
                    dispose();
                });
                getRootPane().setDefaultButton(save);
                panel.add(cancel, "split 2, align right, gaptop 8");
                panel.add(save);
                return panel;
            }
        }.setVisible(true);
    }
    @Override public void setClockKhz(int frequencyKhz) { clockHz = frequencyKhz * 1000L; }

    /** Reads the most recent level supplied by the motherboard. */
    @Override public Boolean readData() { return level; }

    /** Supplies a digital signal level to be held until the next write. */
    @Override public void writeData(Boolean value) { level = value; }

    @Override public Class<Boolean> getDataType() { return Boolean.class; }

    @Override public void advance(int cycles, boolean enabled) {
        if (sink == AudioSink.NULL) return;
        phase += cycles * SAMPLE_RATE;
        while (phase >= clockHz) {
            phase -= clockHz;
            int sample = enabled ? (level ? 2600 : -2600) : 0;
            audio[at++] = (byte) sample;
            audio[at++] = (byte) (sample >> 8);
            if (at == audio.length) {
                sink.accept(audio, at);
                at = 0;
            }
        }
    }

    @Override public void reset() {
        phase = at = 0;
        level = false;
        sink.flushAudio();
    }

    @Override public void destroy() {
        AudioSink closing = sink;
        sink = AudioSink.NULL;
        closing.close();
    }
}
