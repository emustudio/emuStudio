/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.io.audio.SamplePlayer;
import net.emustudio.emulib.recording.RecordingSession;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.emulib.ui.components.RecordingControls;

import javax.swing.*;
import javax.swing.border.BevelBorder;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.io.IOException;

final class DisplayWindow extends DialogBase {
    private static final ImageIcon VOLUME_ICON = GUI.loadIcon("/net/emustudio/plugins/device/spaceinvaders/icons/volume.png", DisplayWindow.class);
    private static final ImageIcon RECORD_ICON = GUI.loadIcon("/net/emustudio/plugins/device/spaceinvaders/icons/record.png", DisplayWindow.class);
    private static final ImageIcon STOP_ICON = GUI.loadIcon("/net/emustudio/plugins/device/spaceinvaders/icons/stop.png", DisplayWindow.class);
    private static final System.Logger LOGGER = System.getLogger(DisplayWindow.class.getName());
    private static final int FRAME_RATE = 60;
    private static final int AUDIO_FRAMES_PER_VIDEO_FRAME = DeviceImpl.SOUND_SAMPLE_RATE / FRAME_RATE;
    private final DisplayPanel display;
    private final SamplePlayer<SoundOutput.Sample> sound;
    private final Dialogs dialogs;
    private final GUI gui;
    private RecordingControls recordingControls;
    private volatile RecordingSession recordingSession;

    DisplayWindow(JFrame parent, MemoryContext<Byte> memory, SpaceInvadersHardware hardware,
                  int scale, boolean colorOverlay, SamplePlayer<SoundOutput.Sample> sound, GUI gui, Dialogs dialogs) {
        super(parent, "Space Invaders", false);
        this.sound = sound;
        this.dialogs = dialogs;
        this.gui = gui;
        display = new DisplayPanel(memory, hardware, scale, colorOverlay);
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel content = new JPanel(new BorderLayout());
        content.add(display, BorderLayout.CENTER);
        content.add(createSoundBar(sound, gui), BorderLayout.SOUTH);
        return content;
    }

    private JPanel createSoundBar(SamplePlayer<SoundOutput.Sample> sound, GUI gui) {
        int initialVolume = sound.getVolumePercent();
        JSlider slider = new JSlider(JSlider.VERTICAL, 0, 100, initialVolume);
        slider.setFocusable(false);
        JLabel title = gui.label("Volume");
        title.setHorizontalAlignment(SwingConstants.CENTER);
        JLabel value = gui.label(initialVolume + "%");
        value.setHorizontalAlignment(SwingConstants.CENTER);
        slider.addChangeListener(e -> {
            int volume = slider.getValue();
            value.setText(volume + "%");
            sound.setVolumePercent(volume);
        });
        JPanel controls = gui.panel("insets 8", "[grow]", "[]6[grow]6[]");
        controls.add(title, "growx, wrap");
        controls.add(slider, "align center, wrap");
        controls.add(value, "growx");
        JPopupMenu popup = new JPopupMenu();
        popup.add(controls);

        Action volumeAction = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (popup.isVisible()) {
                    popup.setVisible(false);
                } else {
                    AbstractButton button = (AbstractButton) e.getSource();
                    Dimension size = popup.getPreferredSize();
                    popup.show(button, Math.max(0, (button.getWidth() - size.width) / 2), -size.height);
                }
            }
        };
        volumeAction.putValue(Action.SMALL_ICON, VOLUME_ICON);
        volumeAction.putValue(Action.SHORT_DESCRIPTION, "Audio volume");
        JToolBar toolbar = gui.toolBar();
        toolbar.add(gui.toolbarButton(volumeAction));
        Action recordAction = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                popup.setVisible(false);
                if (recordingSession == null) {
                    startRecording();
                } else {
                    stopRecording(true);
                }
            }
        };
        recordAction.putValue(Action.SMALL_ICON, RECORD_ICON);
        recordAction.putValue(Action.SHORT_DESCRIPTION, "Start video recording");
        JButton btnRecord = gui.toolbarButton(recordAction);
        recordingControls = new RecordingControls(dialogs, btnRecord, RECORD_ICON, STOP_ICON);
        toolbar.add(btnRecord);

        JPanel bottomBar = gui.panel("insets 0", "[pref!]push", "[40!]");
        bottomBar.setBorder(new BevelBorder(BevelBorder.LOWERED));
        bottomBar.add(toolbar);
        return bottomBar;
    }

    void applySettings(int scale, boolean colorOverlay) {
        display.applySettings(scale, colorOverlay);
        pack();
    }

    void frameReady() {
        RecordingSession session = recordingSession;
        if (session != null) {
            byte[] pcm = sound.captureAudio(AUDIO_FRAMES_PER_VIDEO_FRAME);
            if (!(session.captureVideo(display.captureFrame(DisplayPanel.WIDTH, DisplayPanel.HEIGHT))
                    && session.captureAudio(pcm, pcm.length)) && session.getFailure() != null) {
                SwingUtilities.invokeLater(() -> {
                    if (recordingSession == session) {
                        stopRecording(false);
                        dialogs.showError("Recording stopped: " + session.getFailure().getMessage(), "Recording");
                    }
                });
            }
        }
        display.repaint();
    }

    private void startRecording() {
        try {
            // Encode game pixels; scaling the window adds no detail and makes H.264 much slower.
            recordingSession = new RecordingSession(DisplayPanel.WIDTH, DisplayPanel.HEIGHT,
                    1, FRAME_RATE, DeviceImpl.SOUND_SAMPLE_RATE);
            recordingControls.recordingStarted();
        } catch (IOException e) {
            LOGGER.log(System.Logger.Level.ERROR, "Could not start Space Invaders recording", e);
            dialogs.showError("Could not start recording. Please see log file for details.", "Recording");
        }
    }

    private void stopRecording(boolean saveToFile) {
        RecordingSession session = recordingSession;
        if (session == null) {
            return;
        }
        recordingSession = null;
        recordingControls.stop(session, saveToFile);
    }

    @Override
    public void dispose() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::dispose);
            return;
        }
        stopRecording(false);
        super.dispose();
    }
}
