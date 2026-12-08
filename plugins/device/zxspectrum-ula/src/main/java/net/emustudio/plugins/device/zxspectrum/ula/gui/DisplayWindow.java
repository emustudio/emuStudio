/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.gui;

import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.recording.RecordingSession;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.emulib.ui.components.RecordingControls;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.ula.ULA;
import net.emustudio.plugins.device.zxspectrum.ula.api.KempstonInputContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.border.BevelBorder;
import javax.swing.event.ChangeListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.Objects;

import static javax.swing.Action.SHORT_DESCRIPTION;
import static javax.swing.Action.SMALL_ICON;

public class DisplayWindow extends DialogBase {
    private final static ImageIcon KEYBOARD_ICON = GUI.loadIcon("keyboard.png", DisplayWindow.class);
    private final static ImageIcon VOLUME_ICON = GUI.loadIcon("/net/emustudio/plugins/device/zxspectrum/ula/gui/icons/volume.png", DisplayWindow.class);
    private final static ImageIcon RECORD_ICON = GUI.loadIcon("/net/emustudio/plugins/device/zxspectrum/ula/gui/icons/record.png", DisplayWindow.class);
    private final static ImageIcon STOP_RECORDING_ICON = GUI.loadIcon("/net/emustudio/plugins/device/zxspectrum/ula/gui/icons/stop.png", DisplayWindow.class);
    private final static ImageIcon JOYSTICK_ICON = GUI.loadIcon("icons/joystick.png", DisplayWindow.class);

    public final static int MARGIN = 30;

    private static final Logger LOGGER = LoggerFactory.getLogger(DisplayWindow.class);

    private final DisplayCanvas canvas;
    private final ULA ula;
    private final ModelProfile profile;
    private final Dialogs dialogs;
    private final GUI gui;
    private final KeyboardCanvas keyboardCanvas;
    private final KeyboardDispatcher keyboardDispatcher;
    private final JToolBar toolbar;
    private final KempstonInputContext kempston;
    private RecordingControls recordingControls;

    private volatile RecordingSession recordingSession;

    public DisplayWindow(JFrame parent, ULA ula, ModelProfile profile, Dialogs dialogs, GUI gui,
                         KempstonInputContext kempston) {
        super(parent, profile == ModelProfile.DEFAULT ? "ZX Spectrum" : profile.displayName, false);
        this.gui = gui;
        this.ula = Objects.requireNonNull(ula);
        this.profile = Objects.requireNonNull(profile);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.keyboardCanvas = new KeyboardCanvas(profile, 0);
        this.canvas = new DisplayCanvas(ula, profile, keyboardCanvas);
        this.toolbar = gui.toolBar();
        this.kempston = kempston;

        buildContent();
        addWindowListener(new WindowAdapter() {
            public void windowOpened(WindowEvent winEvt) {
                canvas.redrawNow();
            }

            public void windowClosed(WindowEvent winEvt) {
                closeResources();
            }
        });
        keyboardDispatcher = new KeyboardDispatcher(this);
        KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        manager.addKeyEventDispatcher(keyboardDispatcher);

        keyboardDispatcher.addOnKeyListener(keyboardCanvas);
        keyboardDispatcher.addOnKeyListener(ula);
        if (kempston != null) {
            addKempstonControls();
        } else if (profile.joystick != ModelProfile.Joystick.NONE) {
            addBuiltInJoystickControls();
        }
        validate();
    }

    @Override
    protected boolean shouldCloseOnEscape() {
        // ESC is used for the emulated ZX Spectrum keyboard, not for closing the window
        return false;
    }

    public void destroy() {
        closeResources();
        dispose();
    }

    private void closeResources() {
        stopRecording(false);
        ula.selectJoystickPort(0);
        if (kempston != null) kempston.setActive(false);
        canvas.close();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyboardDispatcher);
        keyboardDispatcher.close();
    }

    @Override
    protected JComponent initializeComponents() {

        JPopupMenu keyboardPopup = createVerticalSliderPopup(
                "Keyboard",
                keyboardCanvas.getAlpha(),
                value -> {
                    keyboardCanvas.setAlpha(value);
                    if (keyboardCanvas.isInteractiveInvisible()) {
                    keyboardCanvas.releaseMouseKeys(ula);
                }
                canvas.repaint();
                }
        );
        JPopupMenu volumePopup = createVerticalSliderPopup(
                "Volume",
                ula.getAudioVolumePercent(),
                ula::setAudioVolumePercent
        );

        JButton btnKeyboard = createToolbarButton(KEYBOARD_ICON, "Keyboard opacity", e ->
                togglePopup((AbstractButton) e.getSource(), keyboardPopup, volumePopup)
        );
        JButton btnVolume = createToolbarButton(VOLUME_ICON, "Beeper volume", e ->
                togglePopup((AbstractButton) e.getSource(), volumePopup, keyboardPopup)
        );
        JButton btnRecord = createToolbarButton(RECORD_ICON, "Start video recording", e -> {
            keyboardPopup.setVisible(false);
            volumePopup.setVisible(false);
            if (recordingSession == null) {
                startRecording();
            } else {
                stopRecording(true);
            }
        });
        recordingControls = new RecordingControls(dialogs, btnRecord, RECORD_ICON, STOP_RECORDING_ICON);

        toolbar.add(btnKeyboard);
        toolbar.add(btnVolume);
        toolbar.add(btnRecord);

        JPanel bottomBar = gui.panel("insets 0", "[pref!]push", "[]");
        bottomBar.setBorder(new BevelBorder(BevelBorder.LOWERED));
        bottomBar.add(toolbar);

        JPanel content = gui.panel("insets 0", "[grow]", "[grow]0[40!]");
        content.add(canvas, "grow, wrap");
        content.add(bottomBar, "growx");
        return content;
    }

    public DisplayCanvas getCanvas() {
        return canvas;
    }

    private void addKempstonControls() {
        keyboardDispatcher.setKeyInterceptor(kempston::onKeyEvent);
        Action toggleJoystick = new AbstractAction(null, JOYSTICK_ICON) {
            @Override
            public void actionPerformed(ActionEvent event) {
                releaseKeyboard();
                kempston.setActive(((AbstractButton) event.getSource()).isSelected() && isFocused());
            }
        };
        toggleJoystick.putValue(SHORT_DESCRIPTION, "Enable joystick");
        JButton mode = gui.toolbarButton(toggleJoystick);
        mode.setModel(new JToggleButton.ToggleButtonModel());
        mode.addItemListener(event -> toggleJoystick.putValue(SHORT_DESCRIPTION,
                mode.isSelected() ? "Disable joystick" : "Enable joystick"));
        mode.setFocusable(false);
        toolbar.addSeparator();
        toolbar.add(mode);
        addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowGainedFocus(WindowEvent event) {
                kempston.setActive(mode.isSelected());
            }

            @Override
            public void windowLostFocus(WindowEvent event) {
                kempston.setActive(false);
            }
        });
    }

    private void addBuiltInJoystickControls() {
        String[] ports = profile.joystick == ModelProfile.Joystick.KEMPSTON
                ? new String[]{"Keyboard", "Kempston"}
                : new String[]{"Keyboard", "Joystick 1", "Joystick 2"};
        JComboBox<String> input = new JComboBox<>(ports);
        input.getAccessibleContext().setAccessibleName("Spectrum input");
        input.setToolTipText("Select joystick input for the arrow keys and Space");
        input.setFocusable(false);
        keyboardDispatcher.setKeyInterceptor(ula::onJoystickKey);
        toolbar.addSeparator();
        toolbar.add(input);
        input.addActionListener(event -> {
            releaseKeyboard();
            ula.selectJoystickPort(input.getSelectedIndex());
        });
        addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(WindowEvent event) {
                ula.releaseJoystick();
            }
        });
    }

    private void releaseKeyboard() {
        keyboardCanvas.releaseMouseKeys(ula);
        ula.resetKeyboard();
    }

    private void startRecording() {
        try {
            Dimension recordingSize = canvas.getRecordingSize();
            RecordingSession session = new RecordingSession(
                    recordingSize.width,
                    recordingSize.height,
                    profile.displayFrameTstates,
                    // Sample CPU frequency at recording-start so the muxer's frame-rate metadata
                    // matches the clock the user is currently running. RecordingSession expects an
                    // int (T-states/sec); cast is safe for any sane Spectrum-class clock (<2 GHz).
                    (int) Math.min(Integer.MAX_VALUE, ula.getCpuFrequencyHz()),
                    ula.getAudioSampleRate()
            );
            recordingSession = session;
            canvas.setFrameListener(frame -> {
                session.captureVideo(frame);
                checkRecordingFailure(session);
            });
            ula.setRecordingSink((pcm, length) -> {
                session.captureAudio(pcm, length);
                checkRecordingFailure(session);
            });
            recordingControls.recordingStarted();
        } catch (IOException e) {
            LOGGER.error("Could not start ZX Spectrum recording", e);
            dialogs.showError("Could not start recording. Please see log file for details.", "Recording");
        }
    }

    private void checkRecordingFailure(RecordingSession session) {
        if (session.getFailure() != null) {
            SwingUtilities.invokeLater(() -> {
                if (recordingSession == session) {
                    stopRecording(false);
                    dialogs.showError("Recording stopped: " + session.getFailure().getMessage(), "Recording");
                }
            });
        }
    }

    private void stopRecording(boolean saveToFile) {
        RecordingSession session = recordingSession;
        if (session == null) {
            return;
        }

        recordingSession = null;
        canvas.setFrameListener(null);
        ula.flushRecordingBuffer();
        ula.setRecordingSink(AudioSink.NULL);
        recordingControls.stop(session, saveToFile);
    }

    private JPopupMenu createVerticalSliderPopup(String title, int initialValue, java.util.function.IntConsumer onChange) {
        JSlider slider = new JSlider(JSlider.VERTICAL, 0, 100, initialValue);
        slider.setFocusable(false);

        JLabel titleLabel = gui.label(title);
        titleLabel.setHorizontalAlignment(SwingConstants.CENTER);

        JLabel valueLabel = gui.label(initialValue + "%");
        valueLabel.setHorizontalAlignment(SwingConstants.CENTER);

        ChangeListener changeListener = e -> {
            int value = slider.getValue();
            valueLabel.setText(value + "%");
            onChange.accept(value);
        };
        slider.addChangeListener(changeListener);

        JPanel panel = gui.panel("insets 8", "[grow]", "[]6[grow]6[]");
        panel.add(titleLabel, "growx, wrap");
        panel.add(slider, "align center, wrap");
        panel.add(valueLabel, "growx");

        JPopupMenu popup = new JPopupMenu();
        popup.add(panel);
        return popup;
    }

    private JButton createToolbarButton(Icon icon, String tooltip, java.util.function.Consumer<ActionEvent> action) {
        Action toolbarAction = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.accept(e);
            }
        };
        toolbarAction.putValue(SMALL_ICON, icon);
        toolbarAction.putValue(SHORT_DESCRIPTION, tooltip);
        return gui.toolbarButton(toolbarAction);
    }

    private void togglePopup(AbstractButton button, JPopupMenu popup, JPopupMenu otherPopup) {
        if (otherPopup.isVisible()) {
            otherPopup.setVisible(false);
        }
        if (popup.isVisible()) {
            popup.setVisible(false);
            return;
        }
        Dimension preferredSize = popup.getPreferredSize();
        int x = Math.max(0, (button.getWidth() - preferredSize.width) / 2);
        int y = -preferredSize.height;
        popup.show(button, x, y);
    }
}
