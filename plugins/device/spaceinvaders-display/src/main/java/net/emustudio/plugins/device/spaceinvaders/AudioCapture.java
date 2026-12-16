/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.plugin.cpu.CPUContext;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.IntSupplier;

/**
 * Mixes the supplied WAV samples against guest CPU time without opening an audio line.
 */
final class AudioCapture implements SoundOutput, CPUContext.PassedCyclesListener, AutoCloseable {
    private final Path path;
    private final OutputStream output;
    private final IntSupplier frequencyKHz;
    private final int volume;
    private final int sampleRate;
    private final short[][] samples = new short[Sample.values().length][];
    private final int[] positions = new int[samples.length];
    private final boolean[] loops = new boolean[samples.length];
    private final ByteBuffer batch = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
    private long remainder;

    AudioCapture(Path path, Path sampleDirectory, IntSupplier frequencyKHz, int volume, int sampleRate)
            throws IOException {
        this.path = path;
        this.frequencyKHz = frequencyKHz;
        this.volume = volume;
        this.sampleRate = sampleRate;
        AudioFormat monoPcm = new AudioFormat(sampleRate, 16, 1, true, false);
        if (!Files.isDirectory(sampleDirectory)) {
            throw new IOException("Cannot read sound samples directory " + sampleDirectory);
        }
        for (int i = 0; i < samples.length; i++) {
            Path sample = sampleDirectory.resolve(i + ".wav");
            if (Files.notExists(sample)) sample = sampleDirectory.resolve(i + ".WAV");
            if (Files.notExists(sample)) continue;
            try (AudioInputStream input = AudioSystem.getAudioInputStream(sample.toFile());
                 AudioInputStream converted = AudioSystem.getAudioInputStream(monoPcm, input)) {
                byte[] data = converted.readAllBytes();
                short[] pcm = new short[data.length / Short.BYTES];
                ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
                if (pcm.length > 0) samples[i] = pcm;
            } catch (UnsupportedAudioFileException | IllegalArgumentException e) {
                throw new IOException("Invalid sound sample " + sample, e);
            }
        }
        stopAll();
        output = new BufferedOutputStream(Files.newOutputStream(path));
    }

    @Override
    public void play(Sample sample, boolean loop) {
        int index = sample.ordinal();
        if (samples[index] == null) return;
        positions[index] = 0;
        loops[index] = loop;
    }

    @Override
    public void stop(Sample sample) {
        positions[sample.ordinal()] = -1;
    }

    @Override
    public void stopAll() {
        Arrays.fill(positions, -1);
    }

    @Override
    public void passedCycles(long cycles) {
        long hz = frequencyKHz.getAsInt() * 1000L;
        if (hz <= 0) return;
        long elapsed = remainder + cycles * sampleRate;
        remainder = elapsed % hz;
        for (long frames = elapsed / hz; frames > 0; frames--) {
            int mix = 0;
            for (int i = 0; i < samples.length; i++) {
                if (positions[i] < 0) continue;
                mix += samples[i][positions[i]++];
                if (positions[i] == samples[i].length) positions[i] = loops[i] ? 0 : -1;
            }
            int scaled = mix * volume / 100;
            short sample = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, scaled));
            batch.putShort(sample).putShort(sample);
            if (!batch.hasRemaining()) flush();
        }
    }

    private void flush() {
        try {
            output.write(batch.array(), 0, batch.position());
            batch.clear();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write arcade audio " + path, e);
        }
    }

    @Override
    public void close() {
        try (OutputStream ignored = output) {
            flush();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot close arcade audio " + path, e);
        }
    }
}
