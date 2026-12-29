/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.recording.RecordingSession;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.ula.Beeper;
import net.emustudio.plugins.device.zxspectrum.ula.Joystick;
import net.emustudio.plugins.device.zxspectrum.ula.Keyboard;
import net.emustudio.plugins.device.zxspectrum.ula.KeyboardOverlay;
import net.emustudio.plugins.device.zxspectrum.ula.Screen;
import net.emustudio.plugins.device.zxspectrum.ula.VideoRecorder;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Window with the picture of the ZX Spectrum, which passes keys to the keyboard and the joystick.
 */
public class UlaWindow {
    private static final String TITLE_RECORD = "Record video";
    private static final FileType VIDEO = new FileType("MP4 video", "mp4");

    private final ApplicationApi applicationApi;
    private final Screen screen;
    private final Keyboard keyboard;
    private final Joystick joystick;
    private final KeyListener joystickInterface; // null if there is none
    private final VideoRecorder recorder;
    private final Window window;
    private final PixelScreen pixelScreen;
    private final Toggle record;
    private final KeyboardPanel keyboardPanel;
    private final IntConsumer saveTransparency;
    private boolean joystickInterfaceUsed;
    private int transparency;
    private int savedTransparency;
    private KeyboardOverlay overlay; // null if it is hidden

    /**
     * Creates the window.
     *
     * @param title                title of the plugin
     * @param applicationApi       emuStudio API
     * @param profile              model of the computer
     * @param screen               picture
     * @param keyboard             keyboard
     * @param joystick             joystick in a built-in port
     * @param joystickInterface    keys of the joystick in another device, or null
     * @param beeper               speaker
     * @param recorder             video recorder
     * @param transparency         transparency of the keyboard overlay, 0 - {@link KeyboardOverlay#MAX_TRANSPARENCY}
     * @param saveTransparency     called when the window closes, if the user changed the transparency
     */
    public UlaWindow(String title, ApplicationApi applicationApi, ModelProfile profile, Screen screen,
                     Keyboard keyboard, Joystick joystick, KeyListener joystickInterface, Beeper beeper,
                     VideoRecorder recorder, int transparency, IntConsumer saveTransparency) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.screen = Objects.requireNonNull(screen);
        this.keyboard = Objects.requireNonNull(keyboard);
        this.joystick = Objects.requireNonNull(joystick);
        this.joystickInterface = joystickInterface;
        this.recorder = Objects.requireNonNull(recorder);
        this.saveTransparency = Objects.requireNonNull(saveTransparency);
        this.transparency = transparency;
        this.savedTransparency = transparency;
        this.window = applicationApi.getGUI().window(title + " - " + profile.displayName);

        KeyListener keys = new Keys();
        this.pixelScreen = window.pixelScreen(screen.getWidth(), screen.getHeight())
                .grow()
                .onKey(keys);

        Toolbar toolbar = window.toolbar();
        toolbar.slider("Keyboard", 0, KeyboardOverlay.MAX_TRANSPARENCY)
                .icon(icon("keyboard"))
                .value(KeyboardOverlay.MAX_TRANSPARENCY - transparency)
                .tooltip("Opacity of the keyboard with labels of the ZX Spectrum; 0 hides it")
                .onChange(opacity -> setTransparency(KeyboardOverlay.MAX_TRANSPARENCY - opacity));
        toolbar.toggle("Clickable keys")
                .icon(icon("click-keyboard"))
                .tooltip("Show keys of the ZX Spectrum, which can be pressed by the mouse")
                .onChange(this::showKeys);
        toolbar.slider("Volume", 0, Beeper.MAX_VOLUME)
                .icon(icon("volume"))
                .value(beeper.getVolume())
                .tooltip("Volume of the speaker")
                .onChange(beeper::setVolume);
        this.record = toolbar.toggle("Record")
                .icon(icon("record"), icon("stop"))
                .tooltip("Record the picture and the sound to a video (.mp4)")
                .onChange(this::setRecording);
        if (profile.joystick != ModelProfile.Joystick.NONE || joystickInterface != null) {
            toolbar.separator();
            addJoystickControls(toolbar, profile);
        }
        this.keyboardPanel = new KeyboardPanel(window, keyboard, pixelScreen::focus);
        setTransparency(transparency);
        window.onKey(keys).onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        screen.attach(pixelScreen);
        window.show();
        pixelScreen.focus();
        screen.redraw();
    }

    private void addJoystickControls(Toolbar toolbar, ModelProfile profile) {
        if (profile.joystick != ModelProfile.Joystick.NONE) {
            toolbar.choice("", joystickPorts(profile))
                    .format(port -> joystickName(profile, port))
                    .select(Joystick.NOT_CONNECTED)
                    .tooltip("Control the keyboard or a joystick by arrows and Space")
                    .onChange(this::connectJoystick);
        }
        if (joystickInterface != null) {
            toolbar.toggle("Joystick")
                    .icon(icon("joystick"))
                    .tooltip("Control the joystick of the connected device by the keys from its settings")
                    .onChange(this::useJoystickInterface);
        }
    }

    private static URL icon(String name) {
        return UlaWindow.class.getResource("icons/" + name + ".svg");
    }

    private static List<Integer> joystickPorts(ModelProfile profile) {
        return profile.joystick == ModelProfile.Joystick.KEMPSTON
                ? List.of(Joystick.NOT_CONNECTED, 1)
                : List.of(Joystick.NOT_CONNECTED, 1, 2);
    }

    private static String joystickName(ModelProfile profile, int port) {
        if (port == Joystick.NOT_CONNECTED) {
            return "Keyboard";
        }
        return profile.joystick == ModelProfile.Joystick.KEMPSTON ? "Kempston" : "Joystick " + port;
    }

    private void setTransparency(int percent) {
        transparency = percent;
        if (percent == KeyboardOverlay.MAX_TRANSPARENCY) {
            overlay = null;
        } else {
            overlay = overlay == null
                    ? new KeyboardOverlay(keyboard, percent)
                    : overlay.withTransparency(percent);
        }
        screen.setOverlay(overlay);
    }

    private void showKeys(boolean visible) {
        keyboardPanel.visible(visible);
        pixelScreen.focus();
    }

    private void connectJoystick(int port) {
        keyboard.focusLost();
        joystick.connect(port);
        pixelScreen.focus();
    }

    private void useJoystickInterface(boolean on) {
        keyboard.focusLost();
        joystickInterface.focusLost();
        joystickInterfaceUsed = on;
        if (on) {
            joystickInterface.focusGained();
        }
        pixelScreen.focus();
    }

    private void closed() {
        screen.attach(null);
        keyboard.releaseClicked();
        if (transparency != savedTransparency) {
            savedTransparency = transparency;
            saveTransparency.accept(transparency);
        }
        record.on(false);
        stopRecording();
    }

    private void setRecording(boolean on) {
        if (on) {
            try {
                recorder.start();
            } catch (IOException e) {
                record.on(false);
                applicationApi.getDialogs().showError("Cannot start recording: " + e.getMessage(), TITLE_RECORD);
            }
        } else {
            stopRecording();
        }
        pixelScreen.focus();
    }

    private void stopRecording() {
        RecordingSession session = recorder.stop();
        if (session != null) {
            Path file = session.getFailure() == null
                    ? applicationApi.getDialogs().saveFile(TITLE_RECORD, null, List.of(VIDEO)).orElse(null)
                    : null;
            // It can take long. The thread is not a daemon, so the video is complete even if emuStudio exits meanwhile.
            new Thread(() -> save(session, file), "zxspectrum-ula-recording").start();
        }
    }

    private void save(RecordingSession session, Path file) {
        IOException failure = session.getFailure();
        try {
            session.stop(file); // null discards it
        } catch (IOException e) {
            failure = e;
        }
        if (failure != null) {
            Dialogs dialogs = applicationApi.getDialogs();
            dialogs.showError("Cannot save the video: " + failure.getMessage(), TITLE_RECORD);
        }
    }

    private class Keys implements KeyListener {
        @Override
        public boolean keyChanged(KeyEvent event) {
            boolean used = joystickInterfaceUsed && joystickInterface.keyChanged(event)
                    || joystick.keyChanged(event)
                    || keyboard.keyChanged(event);
            updateLabels();
            return used;
        }

        @Override
        public void focusGained() {
            if (joystickInterfaceUsed) {
                joystickInterface.focusGained();
            }
        }

        @Override
        public void focusLost() {
            if (joystickInterface != null) {
                joystickInterface.focusLost();
            }
            joystick.focusLost();
            keyboard.focusLost();
            updateLabels();
        }

        private void updateLabels() {
            if (overlay != null) {
                screen.show(); // the CPU does not have to run
            }
        }
    }
}
