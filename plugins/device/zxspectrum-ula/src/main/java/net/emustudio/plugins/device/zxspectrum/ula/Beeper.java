/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.function.DoubleSupplier;

/**
 * Speaker of the ZX Spectrum. EAR and MIC outputs share one wire, so together they make four levels.
 * <p>
 * The emulation thread makes samples from passed CPU cycles. There is silence until the first sound.
 */
@ThreadSafe
public class Beeper implements AutoCloseable {
    public static final int SAMPLE_RATE = 48_000;
    public static final int CHANNELS = 2;
    public static final int MAX_VOLUME = 100;
    private static final int FRAME_SIZE = CHANNELS * Short.BYTES;
    private static final int BUFFER_SIZE = 512 * FRAME_SIZE;
    private static final double AMPLITUDE = 0.1 * Short.MAX_VALUE; // square waves sound louder than others
    private static final double TAPE_AMPLITUDE = AMPLITUDE / 25;

    private final ModelProfile profile;
    private final AudioSink output;
    private final DoubleSupplier frequencyHz;
    @GuardedBy("this")
    private final byte[] buffer = new byte[BUFFER_SIZE];
    @GuardedBy("this")
    private int length;
    @GuardedBy("this")
    private double sampleTime; // part of the next sample which passed, 0 - 1
    @GuardedBy("this")
    private AudioSink recorder = AudioSink.NULL;
    @GuardedBy("this")
    private int volume = MAX_VOLUME;
    @GuardedBy("this")
    private boolean ear;
    @GuardedBy("this")
    private boolean mic;
    @GuardedBy("this")
    private boolean started;
    @GuardedBy("this")
    private int sample;
    private volatile boolean tape; // written only with the lock

    /**
     * Creates the speaker.
     *
     * @param profile     model
     * @param output      where to play the sound; the speaker closes it
     * @param frequencyHz frequency of the CPU
     */
    public Beeper(ModelProfile profile, AudioSink output, DoubleSupplier frequencyHz) {
        this.profile = Objects.requireNonNull(profile);
        this.output = Objects.requireNonNull(output);
        this.frequencyHz = Objects.requireNonNull(frequencyHz);
    }

    public synchronized void setOutput(boolean ear, boolean mic) {
        this.ear = ear;
        this.mic = mic;
        update();
    }

    /**
     * Sets the level of the tape input. It can be heard quietly.
     *
     * @param high true if the level is high
     */
    public void setTape(boolean high) {
        if (tape != high) {
            synchronized (this) {
                tape = high;
                update();
            }
        }
    }

    double getFrequencyHz() {
        return frequencyHz.getAsDouble();
    }

    public synchronized int getVolume() {
        return volume;
    }

    /**
     * Sets the volume.
     *
     * @param volume volume, 0 - {@value #MAX_VOLUME}
     */
    public synchronized void setVolume(int volume) {
        this.volume = volume;
        update();
    }

    /**
     * Sets another output of the same sound. The sound made before belongs to the previous one.
     *
     * @param recorder other output, or {@link AudioSink#NULL}
     */
    public synchronized void setRecorder(AudioSink recorder) {
        flush();
        this.recorder = Objects.requireNonNull(recorder);
    }

    /**
     * Makes the sound of passed CPU cycles.
     *
     * @param cycles number of cycles
     */
    public synchronized void passedCycles(long cycles) {
        sampleTime += cycles * SAMPLE_RATE / getFrequencyHz();
        for (; sampleTime >= 1; sampleTime--) {
            for (int channel = 0; channel < CHANNELS; channel++) {
                buffer[length++] = (byte) sample;
                buffer[length++] = (byte) (sample >> 8);
            }
            if (length == buffer.length) {
                flush();
            }
        }
    }

    public synchronized void reset() {
        ear = false;
        mic = false;
        tape = false;
        started = false;
        sampleTime = 0;
        length = 0;
        update();
        output.flushAudio();
    }

    @Override
    public synchronized void close() {
        flush();
        output.close();
    }

    private void update() {
        started |= ear || mic || tape;
        double level = profile.getSpeakerLevel(ear, mic) * AMPLITUDE + (tape ? TAPE_AMPLITUDE : 0);
        sample = started ? (int) Math.round(level * volume / MAX_VOLUME) : 0;
    }

    private void flush() {
        if (length > 0) {
            output.accept(buffer, length);
            recorder.accept(buffer, length);
            length = 0;
        }
    }
}
