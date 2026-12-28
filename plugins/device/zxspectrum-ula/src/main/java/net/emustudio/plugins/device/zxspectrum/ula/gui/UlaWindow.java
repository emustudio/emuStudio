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
    private static final List<Integer> VOLUMES = List.of(0, 25, 50, 75, Beeper.MAX_VOLUME);
    private static final String KEYS_HELP = "Shift = CAPS SHIFT, Ctrl or Alt = SYMBOL SHIFT, Backspace = DELETE, " +
            "arrows = CAPS SHIFT + 5 - 8";

    private final ApplicationApi applicationApi;
    private final Screen screen;
    private final Keyboard keyboard;
    private final Joystick joystick;
    private final KeyListener joystickInterface; // null if there is none
    private final VideoRecorder recorder;
    private final Window window;
    private final PixelScreen pixelScreen;
    private final Toggle record;
    private boolean joystickInterfaceUsed;
    private int transparency;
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
     * @param transparency         transparency of the keyboard overlay, one of {@link KeyboardOverlay#TRANSPARENCIES}
     * @param onTransparencyChange called when the user selects another transparency
     */
    public UlaWindow(String title, ApplicationApi applicationApi, ModelProfile profile, Screen screen,
                     Keyboard keyboard, Joystick joystick, KeyListener joystickInterface, Beeper beeper,
                     VideoRecorder recorder, int transparency, IntConsumer onTransparencyChange) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.screen = Objects.requireNonNull(screen);
        this.keyboard = Objects.requireNonNull(keyboard);
        this.joystick = Objects.requireNonNull(joystick);
        this.joystickInterface = joystickInterface;
        this.recorder = Objects.requireNonNull(recorder);
        this.transparency = transparency;
        this.window = applicationApi.getGUI().window(title + " - " + profile.displayName);

        Toolbar toolbar = window.toolbar();
        this.record = toolbar.toggle("Record")
                .icon(UlaWindow.class.getResource("icons/record.svg"))
                .tooltip("Record the picture and the sound to a video (.mp4)")
                .onChange(this::setRecording);
        toolbar.toggle("Keyboard")
                .icon(UlaWindow.class.getResource("icons/keyboard.svg"))
                .tooltip("Show the keyboard with labels of the ZX Spectrum")
                .onChange(this::showKeyboard);
        toolbar.choice("Transparency", KeyboardOverlay.TRANSPARENCIES)
                .format(percent -> percent + " %")
                .select(transparency)
                .tooltip("How much of the picture is visible through the keyboard")
                .onChange(percent -> {
                    this.transparency = percent;
                    showKeyboard(overlay != null);
                    onTransparencyChange.accept(percent);
                });
        toolbar.separator();
        toolbar.choice("Volume", VOLUMES)
                .format(volume -> volume + " %")
                .select(beeper.getVolume())
                .onChange(beeper::setVolume);
        if (profile.joystick != ModelProfile.Joystick.NONE) {
            toolbar.choice("Arrows and Space", joystickPorts(profile))
                    .format(port -> joystickName(profile, port))
                    .select(Joystick.NOT_CONNECTED)
                    .tooltip("Control the keyboard or a joystick by arrows and Space")
                    .onChange(this::connectJoystick);
        }
        if (joystickInterface != null) {
            toolbar.toggle("Joystick keys")
                    .tooltip("Control the joystick of the connected device by the keys from its settings")
                    .onChange(this::useJoystickInterface);
        }

        KeyListener keys = new Keys();
        this.pixelScreen = window.pixelScreen(screen.getWidth(), screen.getHeight())
                .grow()
                .tooltip(KEYS_HELP)
                .onKey(keys);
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

    private static List<Integer> joystickPorts(ModelProfile profile) {
        return profile.joystick == ModelProfile.Joystick.KEMPSTON
                ? List.of(Joystick.NOT_CONNECTED, 1)
                : List.of(Joystick.NOT_CONNECTED, 1, 2);
    }

    private static String joystickName(ModelProfile profile, int port) {
        if (port == Joystick.NOT_CONNECTED) {
            return "Keyboard";
        }
        return profile.joystick == ModelProfile.Joystick.KEMPSTON ? "Kempston joystick" : "Joystick " + port;
    }

    private void showKeyboard(boolean on) {
        overlay = on ? new KeyboardOverlay(keyboard, transparency) : null;
        screen.setOverlay(overlay);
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
        pixelScreen.focus();
    }

    private void closed() {
        screen.attach(null);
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
