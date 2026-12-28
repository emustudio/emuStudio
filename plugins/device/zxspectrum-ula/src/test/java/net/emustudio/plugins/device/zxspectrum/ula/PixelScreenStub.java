/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Style;

import java.net.URL;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Pixel screen which remembers the last picture.
 */
public class PixelScreenStub implements PixelScreen {
    volatile int width;
    volatile int height;
    final AtomicInteger draws = new AtomicInteger();
    volatile int[] pixels;
    volatile KeyListener keyListener;
    volatile boolean focused;

    public PixelScreenStub(int width, int height) {
        this.width = width;
        this.height = height;
    }

    int pixel(int x, int y) {
        return pixels[y * width + x];
    }

    @Override
    public void draw(int[] pixels) {
        if (pixels.length != width * height) {
            throw new IllegalArgumentException("Wrong size");
        }
        this.pixels = pixels.clone();
        draws.incrementAndGet();
    }

    @Override
    public void resize(int width, int height) {
        this.width = width;
        this.height = height;
        this.pixels = new int[width * height];
    }

    @Override
    public PixelScreen background(URL image, int x, int y, int width, int height) {
        return this;
    }

    @Override
    public PixelScreen knob(String name, int x, int y, int radius, IntConsumer onChange) {
        return this;
    }

    @Override
    public PixelScreen knobSwitch(String name, int x, int y, int radius, Consumer<Boolean> onChange) {
        return this;
    }

    @Override
    public PixelScreen lamp(int x, int y, int radius, boolean on) {
        return this;
    }

    @Override
    public PixelScreen onKey(KeyListener listener) {
        keyListener = listener;
        return this;
    }

    @Override
    public PixelScreen grow() {
        return this;
    }

    @Override
    public PixelScreen style(Style... styles) {
        return this;
    }

    @Override
    public PixelScreen tooltip(String text) {
        return this;
    }

    @Override
    public PixelScreen enabled(boolean enabled) {
        return this;
    }

    @Override
    public PixelScreen visible(boolean visible) {
        return this;
    }

    @Override
    public void focus() {
        focused = true;
    }
}
