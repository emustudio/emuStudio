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

import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Style;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pixel screen which remembers the last picture.
 */
public class PixelScreenStub implements PixelScreen {
    final int width;
    final int height;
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
        throw new UnsupportedOperationException();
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
