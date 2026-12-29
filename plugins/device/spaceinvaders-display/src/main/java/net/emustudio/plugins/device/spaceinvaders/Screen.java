/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.PixelScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Picture of the cabinet. The monitor is turned by 90 degrees, so a line of the memory is a column of the picture.
 */
@ThreadSafe
public class Screen {
    public static final int WIDTH = 224;
    public static final int HEIGHT = 256;
    static final int MEMORY_START = 0x2400;
    static final int MEMORY_END = 0x3FFF;

    private static final int COLUMN_BYTES = HEIGHT / 8;
    private static final int UFO_END = 64;
    private static final int SHIELDS_START = 184;
    private static final int RED = 0xFF5050;
    private static final int GREEN = 0x50FF50;
    private static final int WHITE = 0xFFFFFF;
    private static final long MIN_DRAW_NANOS = 15_000_000;

    private final MemoryContext<Byte> memory;
    private final boolean colorOverlay;
    @GuardedBy("this")
    private Consumer<int[]> recorder; // null if nothing is recorded
    @GuardedBy("this")
    private long lastDrawNanos;
    private volatile PixelScreen pixelScreen; // null if the window is closed

    /**
     * Creates the picture.
     *
     * @param memory       memory with the picture
     * @param colorOverlay true to color the picture as the plastic overlay of the cabinet did
     */
    public Screen(MemoryContext<Byte> memory, boolean colorOverlay) {
        this.memory = Objects.requireNonNull(memory);
        this.colorOverlay = colorOverlay;
    }

    /**
     * Sets where to draw the picture.
     *
     * @param pixelScreen screen, or null if the window is closed
     */
    public void attach(PixelScreen pixelScreen) {
        this.pixelScreen = pixelScreen;
    }

    boolean isAttached() {
        return pixelScreen != null;
    }

    synchronized void setRecorder(Consumer<int[]> recorder) {
        this.recorder = recorder;
    }

    /**
     * Records and draws a finished frame. If the CPU is faster than the original one, it does not draw all frames.
     */
    synchronized void nextFrame() {
        boolean draw = isAttached() && System.nanoTime() - lastDrawNanos >= MIN_DRAW_NANOS;
        if (!draw && recorder == null) {
            return;
        }
        int[] pixels = render();
        if (recorder != null) {
            recorder.accept(pixels);
        }
        if (draw) {
            draw(pixels);
        }
    }

    /**
     * Draws the current content of the memory.
     */
    public synchronized void redraw() {
        if (isAttached()) {
            draw(render());
        }
    }

    @GuardedBy("this")
    private void draw(int[] pixels) {
        PixelScreen current = pixelScreen;
        if (current != null) {
            lastDrawNanos = System.nanoTime();
            current.draw(pixels);
        }
    }

    /**
     * Makes the picture from the memory.
     *
     * @return pixels by rows, 0xRRGGBB
     */
    int[] render() {
        int[] pixels = new int[WIDTH * HEIGHT];
        for (int x = 0; x < WIDTH; x++) {
            for (int i = 0; i < COLUMN_BYTES; i++) {
                int value = memory.peek(MEMORY_START + x * COLUMN_BYTES + i);
                for (int bit = 0; bit < 8; bit++) {
                    if ((value & 1 << bit) != 0) {
                        int y = HEIGHT - 1 - (i * 8 + bit); // columns start at the bottom
                        pixels[y * WIDTH + x] = color(y);
                    }
                }
            }
        }
        return pixels;
    }

    private int color(int y) {
        if (!colorOverlay) {
            return WHITE;
        }
        return y < UFO_END ? RED : y >= SHIELDS_START ? GREEN : WHITE;
    }
}
