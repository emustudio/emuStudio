/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910.gui;

import java.util.Arrays;

/**
 * Draws a waveform with a grid.
 */
class Waveform {
    static final int WIDTH = 512;
    static final int HEIGHT = 192;
    static final int BACKGROUND = 0x0E121C;
    static final int GRID = 0x2D394F;
    static final int MIDDLE = 0x6B7A93;
    static final int WAVE = 0x4DD6B2;
    private static final int GRID_SIZE = 32;
    private static final int MARGIN = 6;

    private Waveform() {
    }

    /**
     * Draws samples from the left to the right.
     *
     * @param samples   samples
     * @param amplitude maximum value of a sample
     * @return pixels, {@value #WIDTH} x {@value #HEIGHT}
     */
    static int[] draw(short[] samples, int amplitude) {
        int[] pixels = new int[WIDTH * HEIGHT];
        Arrays.fill(pixels, BACKGROUND);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                if (x % GRID_SIZE == 0 || y % GRID_SIZE == 0) {
                    pixels[y * WIDTH + x] = y == HEIGHT / 2 ? MIDDLE : GRID;
                }
            }
        }
        Arrays.fill(pixels, HEIGHT / 2 * WIDTH, (HEIGHT / 2 + 1) * WIDTH, MIDDLE);
        if (samples.length == 0) {
            return pixels;
        }

        int last = 0;
        for (int x = 0; x < WIDTH; x++) {
            // Each column joins all its samples, so that short waves do not disappear.
            int end = Math.max(last + 1, (int) ((long) (x + 1) * samples.length / WIDTH));
            int top = HEIGHT;
            int bottom = 0;
            for (int i = last; i <= Math.min(end, samples.length - 1); i++) {
                int y = toY(samples[i], amplitude);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
            for (int y = top; y <= bottom; y++) {
                pixels[y * WIDTH + x] = WAVE;
            }
            last = Math.min((int) ((long) (x + 1) * samples.length / WIDTH), samples.length - 1);
        }
        return pixels;
    }

    private static int toY(short sample, int amplitude) {
        int y = HEIGHT / 2 - sample * (HEIGHT / 2 - MARGIN) / amplitude;
        return Math.max(0, Math.min(HEIGHT - 1, y));
    }
}
