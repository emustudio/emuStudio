/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.io.audio.AudioSink;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.ZX_SPECTRUM_48K;
import static org.junit.Assert.*;

public class BeeperTest {
    private static final int CPU_HZ = 3_500_000;
    private static final int FRAME_SIZE = Beeper.CHANNELS * Short.BYTES;

    private final ByteArrayOutputStream sound = new ByteArrayOutputStream();
    private final Beeper beeper = new Beeper(ZX_SPECTRUM_48K,
            (samples, length) -> sound.write(samples, 0, length), () -> CPU_HZ);

    private short lastSample() {
        beeper.setRecorder(AudioSink.NULL); // flushes
        byte[] bytes = sound.toByteArray();
        ByteBuffer frame = ByteBuffer.wrap(bytes, bytes.length - FRAME_SIZE, FRAME_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        short left = frame.getShort();
        assertEquals(left, frame.getShort());
        return left;
    }

    private short play(boolean ear, boolean mic) {
        beeper.setOutput(ear, mic);
        beeper.passedCycles(1000);
        return lastSample();
    }

    @Test
    public void testOneSecondOfCyclesIsOneSecondOfSound() {
        for (int i = 0; i < CPU_HZ / 7; i++) {
            beeper.passedCycles(7);
        }
        beeper.close();

        assertEquals(Beeper.SAMPLE_RATE, sound.size() / FRAME_SIZE, 1);
    }

    @Test
    public void testSilenceUntilFirstSound() {
        assertEquals(0, play(false, false));

        short high = play(true, true);
        short low = play(false, false);
        assertTrue(high > 0);
        assertEquals(-high, low);

        beeper.reset();
        assertEquals(0, play(false, false));
    }

    @Test
    public void testEarAndMicMakeFourLevels() {
        short high = play(true, true);
        short ear = play(true, false);
        short mic = play(false, true);
        short low = play(false, false);

        assertTrue(high > ear && ear > mic && mic > low);
    }

    @Test
    public void testTapeIsQuiet() {
        play(true, false);
        short low = play(false, false);
        beeper.setTape(true);
        beeper.passedCycles(1000);
        short tape = lastSample();

        assertTrue(tape > low);
        assertTrue(tape < low * 0.9);
    }

    @Test
    public void testVolume() {
        short full = play(true, true);
        beeper.setVolume(50);
        assertEquals(full / 2.0, play(true, true), 1);
        beeper.setVolume(0);
        assertEquals(0, play(true, true));
    }

    @Test
    public void testRecorderGetsOnlySoundMadeSinceStart() {
        ByteArrayOutputStream recorded = new ByteArrayOutputStream();
        beeper.passedCycles(CPU_HZ / 1000);
        beeper.setRecorder((samples, length) -> recorded.write(samples, 0, length));
        assertEquals(0, recorded.size());

        beeper.passedCycles(CPU_HZ / 1000);
        beeper.setRecorder(AudioSink.NULL);

        assertEquals(48, recorded.size() / FRAME_SIZE, 1);
    }
}
