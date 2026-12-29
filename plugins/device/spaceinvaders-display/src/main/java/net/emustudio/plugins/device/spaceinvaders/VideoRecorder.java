/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.io.recording.RecordingSession;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.util.Objects;

/**
 * Records the picture and the sound to a video. Each frame of the cabinet is one frame of the video.
 */
@ThreadSafe
public class VideoRecorder {
    private final Screen screen;
    private final Mixer mixer;
    @GuardedBy("this")
    private RecordingSession session;

    public VideoRecorder(Screen screen, Mixer mixer) {
        this.screen = Objects.requireNonNull(screen);
        this.mixer = Objects.requireNonNull(mixer);
    }

    /**
     * Starts recording.
     *
     * @throws IOException if temporary files cannot be created
     */
    public synchronized void start() throws IOException {
        if (session == null) {
            RecordingSession newSession = new RecordingSession(Screen.WIDTH, Screen.HEIGHT, FrameClock.FRAME_CYCLES,
                    (int) mixer.getFrequencyHz(), Mixer.SAMPLE_RATE);
            session = newSession;
            mixer.setRecorder(newSession::captureAudio);
            screen.setRecorder(newSession::captureVideo);
        }
    }

    /**
     * Stops recording.
     *
     * @return recording which the caller must save or discard; or null if nothing was recorded
     */
    public synchronized RecordingSession stop() {
        RecordingSession finished = session;
        session = null;
        screen.setRecorder(null);
        mixer.setRecorder(AudioSink.NULL);
        return finished;
    }
}
