/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.recording.RecordingSession;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.spaceinvaders.CabinetPorts;
import net.emustudio.plugins.device.spaceinvaders.Mixer;
import net.emustudio.plugins.device.spaceinvaders.Screen;
import net.emustudio.plugins.device.spaceinvaders.VideoRecorder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Window with the monitor of the cabinet, which passes keys to its controls.
 */
public class CabinetWindow {
    private static final String TITLE_RECORD = "Record video";
    private static final FileType VIDEO = new FileType("MP4 video", "mp4");
    private static final List<Integer> VOLUMES = List.of(0, 25, 50, 75, Mixer.MAX_VOLUME);
    private static final String KEYS_HELP = "C = insert a coin, 1 or 2 = start with one or two players, " +
            "Left and Right = move, Space = fire, T = tilt";

    private final ApplicationApi applicationApi;
    private final Screen screen;
    private final VideoRecorder recorder;
    private final Window window;
    private final PixelScreen pixelScreen;
    private final Toggle record; // null in a text terminal

    /**
     * Creates the window.
     *
     * @param title          title of the plugin
     * @param applicationApi emuStudio API
     * @param screen         picture
     * @param controls       controls of the cabinet
     * @param mixer          sounds
     * @param recorder       video recorder
     * @param saveSoundOn    called when the user turns the sound on or off
     */
    public CabinetWindow(String title, ApplicationApi applicationApi, Screen screen, CabinetPorts controls, Mixer mixer,
                         VideoRecorder recorder, Consumer<Boolean> saveSoundOn) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.screen = Objects.requireNonNull(screen);
        this.recorder = Objects.requireNonNull(recorder);
        this.window = applicationApi.getGUI().window(title);

        Consumer<Boolean> focusChanged = focused -> {
            if (!focused) {
                controls.focusLost();
            }
        };
        this.pixelScreen = window.pixelScreen(Screen.WIDTH, Screen.HEIGHT)
                .grow()
                .tooltip(KEYS_HELP)
                .onKey(controls)
                .onFocus(focusChanged);

        Toolbar toolbar = window.toolbar();
        if (applicationApi.getRunMode().isGui()) {
            this.record = toolbar.toggle("Record")
                    .icon(CabinetWindow.class.getResource("icons/record.svg"))
                    .tooltip("Record the picture and the sound to a video (.mp4)")
                    .onChange(this::setRecording);
            toolbar.separator();
        } else {
            this.record = null;
        }
        Toggle sound = toolbar.toggle("Sound")
                .icon(CabinetWindow.class.getResource("icons/volume.svg"))
                .on(mixer.isSoundOn())
                .tooltip("Turn the sound on or off");
        Choice<Integer> volumes = toolbar.choice("Volume", VOLUMES)
                .format(volume -> volume + " %")
                .select(mixer.getVolume())
                .enabled(mixer.isSoundOn())
                .onChange(volume -> {
                    mixer.setVolume(volume);
                    focus();
                });
        sound.onChange(on -> {
            mixer.setSoundOn(on);
            volumes.enabled(on);
            saveSoundOn.accept(on);
            focus();
        });
        window.onKey(controls).onFocus(focusChanged).onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        screen.attach(pixelScreen);
        window.show();
        focus();
        screen.redraw();
    }

    private void focus() {
        pixelScreen.focus();
    }

    private void closed() {
        screen.attach(null);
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
        focus();
    }

    private void stopRecording() {
        RecordingSession session = recorder.stop();
        if (session != null) {
            Path file = session.getFailure() == null
                    ? applicationApi.getDialogs().saveFile(TITLE_RECORD, null, List.of(VIDEO)).orElse(null)
                    : null;
            // It can take long. The thread is not a daemon, so the video is complete even if emuStudio exits meanwhile.
            new Thread(() -> save(session, file), "spaceinvaders-display-recording").start();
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
            applicationApi.getDialogs().showError("Cannot save the video: " + failure.getMessage(), TITLE_RECORD);
        }
    }
}
