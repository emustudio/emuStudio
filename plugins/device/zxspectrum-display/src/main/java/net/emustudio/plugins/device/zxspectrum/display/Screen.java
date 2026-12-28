/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.zxspectrum.display;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.PixelScreen;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Picture of the ZX Spectrum: the bitmap and attributes in the memory, and the border around them.
 * <p>
 * The emulation thread draws it after each frame, other threads when the CPU does not run.
 */
@ThreadSafe
public class Screen {
    private static final Logger LOGGER = LoggerFactory.getLogger(Screen.class);

    public static final int WIDTH = 256;
    public static final int HEIGHT = 192;
    public static final int BITMAP_START = 0x4000;
    public static final int ATTRIBUTES_START = 0x5800;
    public static final int END = 0x5AFF;
    public static final int FLASH_FRAMES = 16;
    public static final int RESET_BORDER = 7;

    private static final int NORMAL = 0xD8;
    private static final int BRIGHT = 0xFF;

    private final MemoryContext<Byte> memory;
    private final int borderSize;
    private final int width;
    private final int height;
    private final int[] pixels; // guarded by this
    private final AtomicInteger frames = new AtomicInteger();
    private volatile int border = RESET_BORDER;
    private volatile PixelScreen target;
    private boolean memoryErrorLogged; // guarded by this

    /**
     * Creates the screen.
     *
     * @param memory     memory with the bitmap and attributes
     * @param borderSize width of the border in pixels
     */
    public Screen(MemoryContext<Byte> memory, int borderSize) {
        if (borderSize < 0) {
            throw new IllegalArgumentException("Border size must not be negative, but is " + borderSize);
        }
        this.memory = memory;
        this.borderSize = borderSize;
        this.width = WIDTH + 2 * borderSize;
        this.height = HEIGHT + 2 * borderSize;
        this.pixels = new int[width * height];
    }

    /**
     * Returns the address of 8 pixels in the bitmap. Lines are interleaved: the address has bits
     * {@code 010 y7 y6 y2 y1 y0 y5 y4 y3 c4 c3 c2 c1 c0}.
     *
     * @param y      line, 0 - 191
     * @param column column of 8 pixels, 0 - 31
     * @return address
     */
    public static int bitmapAddress(int y, int column) {
        return BITMAP_START | ((y & 0xC0) << 5) | ((y & 0x07) << 8) | ((y & 0x38) << 2) | column;
    }

    /**
     * Returns the address of the attribute of 8 x 8 pixels.
     *
     * @param y      line, 0 - 191
     * @param column column of 8 pixels, 0 - 31
     * @return address
     */
    public static int attributeAddress(int y, int column) {
        return ATTRIBUTES_START + (y >> 3) * 32 + column;
    }

    /**
     * Returns the colour of the Spectrum. Bright black is black.
     *
     * @param index  colour 0 - 7: bit 0 is blue, bit 1 red and bit 2 green
     * @param bright true for the bright version
     * @return colour 0xRRGGBB
     */
    public static int colour(int index, boolean bright) {
        int intensity = bright ? BRIGHT : NORMAL;
        int red = (index & 2) != 0 ? intensity : 0;
        int green = (index & 4) != 0 ? intensity : 0;
        int blue = (index & 1) != 0 ? intensity : 0;
        return (red << 16) | (green << 8) | blue;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getBorder() {
        return border;
    }

    /**
     * Sets the colour of the border.
     *
     * @param colour colour 0 - 7, other bits are ignored
     */
    public void setBorder(int colour) {
        border = colour & 7;
    }

    /**
     * Counts a frame. Every {@value #FLASH_FRAMES} frames, ink and paper of flashing characters swap.
     */
    public void nextFrame() {
        frames.incrementAndGet();
    }

    public boolean isFlashInverted() {
        return (frames.get() / FLASH_FRAMES) % 2 == 1;
    }

    /**
     * Sets the border colour and the flash as after power on.
     */
    public void reset() {
        border = RESET_BORDER;
        frames.set(0);
    }

    /**
     * Sets the widget which shows the picture.
     *
     * @param target widget
     */
    public void attach(PixelScreen target) {
        this.target = target;
    }

    public boolean isAttached() {
        return target != null;
    }

    /**
     * Draws the picture on the widget, if there is one.
     */
    public synchronized void redraw() {
        PixelScreen current = target;
        if (current != null) {
            current.draw(render());
        }
    }

    /**
     * Draws the picture.
     *
     * @return pixels 0xRRGGBB by rows; the array is reused by the next call
     */
    synchronized int[] render() {
        int borderColour = colour(border, false);
        Arrays.fill(pixels, 0, borderSize * width, borderColour);
        Arrays.fill(pixels, (borderSize + HEIGHT) * width, pixels.length, borderColour);
        for (int y = 0; y < HEIGHT; y++) {
            int row = (borderSize + y) * width;
            Arrays.fill(pixels, row, row + borderSize, borderColour);
            Arrays.fill(pixels, row + borderSize + WIDTH, row + width, borderColour);
        }
        try {
            renderPaper();
        } catch (RuntimeException e) {
            if (!memoryErrorLogged) {
                memoryErrorLogged = true;
                LOGGER.error("Cannot read the screen memory at {} - {}",
                        Numbers.formatHex(BITMAP_START, 16), Numbers.formatHex(END, 16), e);
            }
        }
        return pixels;
    }

    private void renderPaper() {
        boolean flashInverted = isFlashInverted();
        for (int y = 0; y < HEIGHT; y++) {
            int position = (borderSize + y) * width + borderSize;
            for (int column = 0; column < 32; column++) {
                int bitmap = memory.peek(bitmapAddress(y, column)) & 0xFF;
                int attribute = memory.peek(attributeAddress(y, column)) & 0xFF;
                boolean bright = (attribute & 0x40) != 0;
                int ink = colour(attribute & 7, bright);
                int paper = colour((attribute >> 3) & 7, bright);
                if (flashInverted && (attribute & 0x80) != 0) {
                    int swap = ink;
                    ink = paper;
                    paper = swap;
                }
                for (int bit = 0x80; bit != 0; bit >>= 1) {
                    pixels[position++] = (bitmap & bit) != 0 ? ink : paper;
                }
            }
        }
    }
}
