/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910.gui;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WaveformTest {

    @Test
    public void testDrawsWholeWave() {
        short[] samples = new short[2048];
        Arrays.fill(samples, 0, 1024, (short) 1000);
        Arrays.fill(samples, 1024, 2048, (short) -1000);
        int[] pixels = Waveform.draw(samples, 1000);

        assertTrue(findWave(pixels, 0) < 10);
        assertTrue(findWave(pixels, Waveform.WIDTH - 1) > Waveform.HEIGHT - 10);
        int edge = 0;
        for (int y = 0; y < Waveform.HEIGHT; y++) {
            edge += pixels[y * Waveform.WIDTH + Waveform.WIDTH / 2 - 1] == Waveform.WAVE ? 1 : 0;
        }
        assertTrue("The edge is joined", edge > Waveform.HEIGHT - 20);
    }

    @Test
    public void testFewSamples() {
        assertEquals(Waveform.MIDDLE, Waveform.draw(new short[0], 1000)[Waveform.HEIGHT / 2 * Waveform.WIDTH]);
        assertEquals(Waveform.HEIGHT / 2, findWave(Waveform.draw(new short[3], 1000), Waveform.WIDTH - 1));
    }

    private static int findWave(int[] pixels, int x) {
        for (int y = 0; y < Waveform.HEIGHT; y++) {
            if (pixels[y * Waveform.WIDTH + x] == Waveform.WAVE) {
                return y;
            }
        }
        return -1;
    }
}
