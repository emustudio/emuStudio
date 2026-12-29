/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.recording.RecordingSession;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.zxspectrum.bus.api.JoystickKeys;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.ula.Beeper;
import net.emustudio.plugins.device.zxspectrum.ula.Joystick;
import net.emustudio.plugins.device.zxspectrum.ula.Keyboard;
import net.emustudio.plugins.device.zxspectrum.ula.Screen;
import net.emustudio.plugins.device.zxspectrum.ula.VideoRecorder;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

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
    private final JoystickKeys joystickInterface; // null if there is none
    private final VideoRecorder recorder;
    private final Window window;
    private final PixelScreen pixelScreen;
    private final Toggle record; // null in a text terminal
    private final KeyboardPicture keyboardPicture; // null in a text terminal
    private boolean joystickInterfaceUsed;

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
     */
    public UlaWindow(String title, ApplicationApi applicationApi, ModelProfile profile, Screen screen,
                     Keyboard keyboard, Joystick joystick, JoystickKeys joystickInterface, Beeper beeper,
                     VideoRecorder recorder) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.screen = Objects.requireNonNull(screen);
        this.keyboard = Objects.requireNonNull(keyboard);
        this.joystick = Objects.requireNonNull(joystick);
        this.joystickInterface = joystickInterface;
        this.recorder = Objects.requireNonNull(recorder);
        this.window = applicationApi.getGUI().window(title + " - " + profile.displayName);

        this.pixelScreen = window.pixelScreen(screen.getWidth(), screen.getHeight())
                .grow()
                .onKey(this::keyChanged)
                .onFocus(this::focusChanged);

        boolean graphical = applicationApi.getRunMode().isGui();
        Toolbar toolbar = window.toolbar();
        if (graphical) {
            toolbar.toggle("Keyboard")
                    .icon(icon("keyboard"))
                    .tooltip("Show the keyboard of the ZX Spectrum")
                    .onChange(this::showKeyboard);
        }
        toolbar.slider("Volume", 0, Beeper.MAX_VOLUME)
                .icon(icon("volume"))
                .value(beeper.getVolume())
                .tooltip("Volume of the speaker")
                .onChange(beeper::setVolume);
        this.record = graphical
                ? toolbar.toggle("Record")
                        .icon(icon("record"), icon("stop"))
                        .tooltip("Record the picture and the sound to a video (.mp4)")
                        .onChange(this::setRecording)
                : null;
        if (profile.joystick != ModelProfile.Joystick.NONE || joystickInterface != null) {
            toolbar.separator();
            addJoystickControls(toolbar, profile);
        }
        this.keyboardPicture = graphical ? new KeyboardPicture(window, keyboard) : null;
        window.onKey(this::keyChanged).onFocus(this::focusChanged).onClose(this::closed);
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

    private void showKeyboard(boolean visible) {
        keyboardPicture.visible(visible);
        pixelScreen.focus();
    }

    private void connectJoystick(int port) {
        keyboard.focusLost();
        joystick.connect(port);
        pixelScreen.focus();
    }

    private void useJoystickInterface(boolean on) {
        keyboard.focusLost();
        joystickInterface.focusChanged(false);
        joystickInterfaceUsed = on;
        if (on) {
            joystickInterface.focusChanged(true);
        }
        pixelScreen.focus();
    }

    private void closed() {
        screen.attach(null);
        keyboard.releaseClicked();
        if (record != null) {
            record.on(false);
            stopRecording();
        }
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

    private boolean keyChanged(KeyEvent event) {
        return joystickInterfaceUsed && joystickInterface.keyChanged(event)
                || joystick.keyChanged(event)
                || keyboard.keyChanged(event);
    }

    private void focusChanged(boolean focused) {
        if (joystickInterfaceUsed) {
            joystickInterface.focusChanged(focused);
        }
        if (!focused) {
            joystick.focusLost();
            keyboard.focusLost();
        }
    }
}
