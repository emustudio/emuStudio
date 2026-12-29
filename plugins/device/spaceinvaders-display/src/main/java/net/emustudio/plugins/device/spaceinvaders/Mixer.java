/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.io.audio.AudioSink;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleSupplier;

/**
 * Mixes sounds of the cabinet. The emulation thread makes samples from passed CPU cycles.
 */
@ThreadSafe
public class Mixer implements AutoCloseable {
    public static final int SAMPLE_RATE = 48_000;
    public static final int CHANNELS = 2;
    public static final int MAX_VOLUME = 100;
    static final int DEFAULT_VOLUME = 25;
    private static final int BUFFER_SIZE = 512 * CHANNELS * Short.BYTES;
    private static final int STOPPED = -1;

    private final AudioSink output;
    private final DoubleSupplier frequencyHz;
    private final Map<Sound, short[]> samples;
    @GuardedBy("this")
    private final int[] positions = new int[Sound.values().length];
    @GuardedBy("this")
    private final boolean[] loops = new boolean[positions.length];
    @GuardedBy("this")
    private final byte[] buffer = new byte[BUFFER_SIZE];
    @GuardedBy("this")
    private int length;
    @GuardedBy("this")
    private double sampleTime; // part of the next sample which passed, 0 - 1
    @GuardedBy("this")
    private AudioSink recorder = AudioSink.NULL;
    @GuardedBy("this")
    private int volume = DEFAULT_VOLUME;
    @GuardedBy("this")
    private boolean soundOn = true;

    /**
     * Creates the mixer.
     *
     * @param output      where to play the sound; the mixer closes it
     * @param samples     samples of sounds, mono at {@value #SAMPLE_RATE} Hz; a sound which is missing is silent
     * @param frequencyHz frequency of the CPU
     */
    public Mixer(AudioSink output, Map<Sound, short[]> samples, DoubleSupplier frequencyHz) {
        this.output = Objects.requireNonNull(output);
        this.samples = new EnumMap<>(Sound.class);
        this.samples.putAll(samples);
        this.frequencyHz = Objects.requireNonNull(frequencyHz);
        Arrays.fill(positions, STOPPED);
    }

    synchronized void play(Sound sound, boolean loop) {
        short[] sample = samples.get(sound);
        if (sample != null && sample.length > 0) {
            positions[sound.ordinal()] = 0;
            loops[sound.ordinal()] = loop;
        }
    }

    synchronized void stop(Sound sound) {
        positions[sound.ordinal()] = STOPPED;
    }

    synchronized void stopAll() {
        Arrays.fill(positions, STOPPED);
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
    }

    public synchronized boolean isSoundOn() {
        return soundOn;
    }

    /**
     * Turns the sound of all outputs on or off. The volume stays.
     *
     * @param soundOn false for silence
     */
    public synchronized void setSoundOn(boolean soundOn) {
        this.soundOn = soundOn;
    }

    /**
     * Sets another output of the same sound. The sound made before belongs to the previous one.
     *
     * @param recorder other output, or {@link AudioSink#NULL}
     */
    synchronized void setRecorder(AudioSink recorder) {
        flush();
        this.recorder = Objects.requireNonNull(recorder);
    }

    /**
     * Makes the sound of passed CPU cycles.
     *
     * @param cycles number of cycles
     */
    synchronized void passedCycles(long cycles) {
        sampleTime += cycles * SAMPLE_RATE / getFrequencyHz();
        for (; sampleTime >= 1; sampleTime--) {
            int sample = nextSample();
            for (int channel = 0; channel < CHANNELS; channel++) {
                buffer[length++] = (byte) sample;
                buffer[length++] = (byte) (sample >> 8);
            }
            if (length == buffer.length) {
                flush();
            }
        }
    }

    synchronized void reset() {
        stopAll();
        sampleTime = 0;
        length = 0;
        output.flushAudio();
    }

    @Override
    public synchronized void close() {
        flush();
        output.close();
    }

    @GuardedBy("this")
    private int nextSample() {
        int mix = 0;
        for (Map.Entry<Sound, short[]> entry : samples.entrySet()) {
            int sound = entry.getKey().ordinal();
            if (positions[sound] != STOPPED) {
                short[] sample = entry.getValue();
                mix += sample[positions[sound]++];
                if (positions[sound] == sample.length) {
                    positions[sound] = loops[sound] ? 0 : STOPPED;
                }
            }
        }
        if (!soundOn) {
            return 0;
        }
        return Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, mix * volume / MAX_VOLUME));
    }

    @GuardedBy("this")
    private void flush() {
        if (length > 0) {
            output.accept(buffer, length);
            recorder.accept(buffer, length);
            length = 0;
        }
    }
}
