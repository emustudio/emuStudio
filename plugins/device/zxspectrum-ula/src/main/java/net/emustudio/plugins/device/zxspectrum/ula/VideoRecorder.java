/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.io.recording.RecordingSession;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;

/**
 * Records the picture and the sound to a video. Each frame of the Spectrum is one frame of the video.
 */
@ThreadSafe
public class VideoRecorder {
    private final ModelProfile profile;
    private final Screen screen;
    private final Beeper beeper;
    @GuardedBy("this")
    private RecordingSession session;

    public VideoRecorder(ModelProfile profile, Screen screen, Beeper beeper) {
        this.profile = profile;
        this.screen = screen;
        this.beeper = beeper;
    }

    /**
     * Starts recording.
     *
     * @throws IOException if temporary files cannot be created
     */
    public synchronized void start() throws IOException {
        if (session == null) {
            RecordingSession newSession = new RecordingSession(screen.getWidth(), screen.getHeight(),
                    profile.frameTstates, (int) beeper.getFrequencyHz(), Beeper.SAMPLE_RATE);
            session = newSession;
            beeper.setRecorder(newSession::captureAudio);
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
        beeper.setRecorder(AudioSink.NULL);
        return finished;
    }
}
