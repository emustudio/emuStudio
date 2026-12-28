/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.jcip.annotations.Immutable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Picture of the host keyboard with labels of the ZX Spectrum, drawn over the bottom of the screen. The labels show what
 * the keys mean with the shift which is pressed.
 */
@Immutable
public class KeyboardOverlay {
    /**
     * Transparency of a keyboard which cannot be seen, in percent.
     */
    public static final int MAX_TRANSPARENCY = 100;
    public static final int DEFAULT_TRANSPARENCY = MAX_TRANSPARENCY;

    private final Keyboard keyboard;
    private final int transparency;
    private final int width;
    private final int height;
    private final int[] labels;
    private final int[] capsShiftLabels;
    private final int[] symbolShiftLabels;

    /**
     * Creates the overlay.
     *
     * @param keyboard     keyboard whose shifts choose the labels
     * @param transparency how much of the picture is visible through the keyboard, 0 - {@value #MAX_TRANSPARENCY} percent
     */
    public KeyboardOverlay(Keyboard keyboard, int transparency) {
        this.keyboard = Objects.requireNonNull(keyboard);
        this.transparency = transparency;
        BufferedImage image = load("keyboard.png");
        this.width = image.getWidth();
        this.height = image.getHeight();
        this.labels = pixels(image);
        this.capsShiftLabels = pixels(load("keyboard-caps.png"));
        this.symbolShiftLabels = pixels(load("keyboard-symbol.png"));
    }

    private KeyboardOverlay(KeyboardOverlay other, int transparency) {
        this.keyboard = other.keyboard;
        this.transparency = transparency;
        this.width = other.width;
        this.height = other.height;
        this.labels = other.labels;
        this.capsShiftLabels = other.capsShiftLabels;
        this.symbolShiftLabels = other.symbolShiftLabels;
    }

    /**
     * Returns the same keyboard with another transparency. It does not load the pictures again.
     *
     * @param transparency how much of the picture is visible through the keyboard, 0 - {@value #MAX_TRANSPARENCY} percent
     * @return new overlay
     */
    public KeyboardOverlay withTransparency(int transparency) {
        return new KeyboardOverlay(this, transparency);
    }

    private static BufferedImage load(String name) {
        try {
            return ImageIO.read(Objects.requireNonNull(KeyboardOverlay.class.getResource("gui/" + name), name));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + name, e);
        }
    }

    private int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, width, height, null, 0, width);
    }

    /**
     * Returns how many times a picture must be enlarged, so the keyboard fits in.
     *
     * @param pictureWidth width of the picture in pixels
     * @return zoom, at least 1
     */
    int getZoom(int pictureWidth) {
        return (width + pictureWidth - 1) / pictureWidth;
    }

    /**
     * Draws the keyboard to the middle of the bottom of a picture.
     *
     * @param picture       pixels 0xRRGGBB by rows
     * @param pictureWidth  width of the picture, not smaller than the keyboard
     * @param pictureHeight height of the picture, not smaller than the keyboard
     */
    void draw(int[] picture, int pictureWidth, int pictureHeight) {
        int[] source = currentLabels();
        int left = (pictureWidth - width) / 2;
        int top = pictureHeight - height;
        for (int y = 0; y < height; y++) {
            int position = (top + y) * pictureWidth + left;
            for (int x = 0; x < width; x++, position++) {
                picture[position] = blend(source[y * width + x], picture[position]);
            }
        }
    }

    private int[] currentLabels() {
        if (keyboard.isPressed(Keyboard.SYMBOL_SHIFT)) {
            return symbolShiftLabels;
        }
        return keyboard.isPressed(Keyboard.CAPS_SHIFT) ? capsShiftLabels : labels;
    }

    private int blend(int argb, int background) {
        int alpha = (argb >>> 24) * (MAX_TRANSPARENCY - transparency) / MAX_TRANSPARENCY; // corners of the keyboard are transparent always
        int result = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int over = (argb >>> shift) & 0xFF;
            int under = (background >>> shift) & 0xFF;
            result |= (over * alpha + under * (255 - alpha)) / 255 << shift;
        }
        return result;
    }
}
