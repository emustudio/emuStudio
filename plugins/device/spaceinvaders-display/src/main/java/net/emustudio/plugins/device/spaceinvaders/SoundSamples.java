/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

/**
 * Loads samples of the cabinet sounds.
 */
final class SoundSamples {
    private static final Logger LOGGER = LoggerFactory.getLogger(SoundSamples.class);
    private static final AudioFormat FORMAT = new AudioFormat(Mixer.SAMPLE_RATE, Short.SIZE, 1, true, false);

    private SoundSamples() {
    }

    /**
     * Loads samples from a directory. Samples which are missing or cannot be read are only logged.
     *
     * @param directory directory with files {@code 0.wav} - {@code 9.wav}
     * @return samples in the format of the {@link Mixer}
     */
    static Map<Sound, short[]> load(Path directory) {
        Map<Sound, short[]> samples = new EnumMap<>(Sound.class);
        if (!Files.isDirectory(directory)) {
            LOGGER.warn("There is no sound, because the directory with sound samples does not exist: {}",
                    directory.toAbsolutePath());
            return samples;
        }
        for (Sound sound : Sound.values()) {
            Path upperCase = directory.resolve(sound.ordinal() + ".WAV");
            Path file = Files.exists(upperCase) ? upperCase : directory.resolve(sound.ordinal() + ".wav");
            try {
                samples.put(sound, read(file));
            } catch (IOException | UnsupportedAudioFileException | IllegalArgumentException e) {
                LOGGER.warn("Sound {} is silent, because its sample cannot be loaded: {}", sound, e.toString());
            }
        }
        return samples;
    }

    private static short[] read(Path file) throws IOException, UnsupportedAudioFileException {
        try (AudioInputStream input = AudioSystem.getAudioInputStream(file.toFile());
             AudioInputStream converted = AudioSystem.getAudioInputStream(FORMAT, input)) {
            byte[] data = converted.readAllBytes();
            short[] sample = new short[data.length / Short.BYTES];
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(sample);
            return sample;
        }
    }
}
