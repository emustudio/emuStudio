/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.PixelScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * A screen of pixels. It keeps only the last picture.
 */
@ThreadSafe
public final class PixelScreenWidget extends AbstractWidget<PixelScreen> implements PixelScreen {
    private volatile KeyListener onKey;

    @GuardedBy("this")
    private int width;
    @GuardedBy("this")
    private int height;
    @GuardedBy("this")
    private int[] pixels;
    @GuardedBy("this")
    private long frame;
    @GuardedBy("this")
    private Background background;
    @GuardedBy("this")
    private final List<Knob> knobs = new ArrayList<>();
    @GuardedBy("this")
    private final List<Part> darkLamps = new ArrayList<>();

    PixelScreenWidget(AbstractWidget<?> parent, int width, int height) {
        super(Objects.requireNonNull(parent));
        allocate(width, height);
    }

    @Override
    public void draw(int[] pixels) {
        synchronized (this) {
            if (pixels.length != this.pixels.length) {
                throw new IllegalArgumentException(
                        "The picture has " + pixels.length + " pixels instead of " + width + " x " + height
                );
            }
            System.arraycopy(pixels, 0, this.pixels, 0, pixels.length);
            frame++;
        }
        changed();
    }

    @Override
    public void resize(int width, int height) {
        synchronized (this) {
            allocate(width, height);
        }
        layoutChanged();
    }

    @Override
    public PixelScreen background(URL image, int x, int y, int width, int height) {
        Background newBackground = new Background(image, x, y, width, height);
        synchronized (this) {
            this.background = newBackground;
        }
        layoutChanged();
        return this;
    }

    @Override
    public PixelScreen knob(String name, int x, int y, int radius, IntConsumer onChange) {
        return add(new Knob(name, x, y, radius, false, onChange));
    }

    @Override
    public PixelScreen knobSwitch(String name, int x, int y, int radius, Consumer<Boolean> onChange) {
        return add(new Knob(name, x, y, radius, true,
                (onChange == null) ? null : value -> onChange.accept(value == Knob.AS_IN_PICTURE)));
    }

    @Override
    public PixelScreen lamp(int x, int y, int radius, boolean on) {
        Part lamp = new Part(x, y, radius);
        synchronized (this) {
            darkLamps.removeIf(other -> other.x == x && other.y == y);
            if (!on) {
                darkLamps.add(lamp);
            }
        }
        changed();
        return this;
    }

    @Override
    public PixelScreen onKey(KeyListener listener) {
        this.onKey = listener;
        return this;
    }

    public synchronized int getWidth() {
        return width;
    }

    public synchronized int getHeight() {
        return height;
    }

    /**
     * @return picture around the screen; null if there is none
     */
    public synchronized Background getBackground() {
        return background;
    }

    /**
     * @return knobs of the background
     */
    public synchronized List<Knob> getKnobs() {
        return List.copyOf(knobs);
    }

    /**
     * @return lamps of the background which are turned off
     */
    public synchronized List<Part> getDarkLamps() {
        return List.copyOf(darkLamps);
    }

    /**
     * Turns a knob. Called on the UI thread.
     *
     * @param knob  knob of this screen
     * @param value new value; it is moved to the range of the knob
     */
    public void userTurn(Knob knob, int value) {
        int newValue = Math.max(0, Math.min(Knob.MAX, value));
        if (newValue != knob.value) {
            knob.value = newValue;
            if (knob.onChange != null) {
                Callbacks.run(getWindow(), () -> knob.onChange.accept(newValue));
            }
            changed();
        }
    }

    /**
     * Copies the last picture, if it is newer than the one which the caller has.
     *
     * @param knownFrame number of the picture which the caller has; -1 for none
     * @param target     gives an array for the picture, of the current size
     * @return number of the current picture
     */
    public synchronized long read(long knownFrame, Target target) {
        if (knownFrame != frame) {
            System.arraycopy(pixels, 0, target.pixels(width, height), 0, pixels.length);
        }
        return frame;
    }

    /**
     * Tells whether the plugin listens to keys of the screen.
     *
     * @return true if there is a key listener
     */
    public boolean hasKeyListener() {
        return onKey != null;
    }

    /**
     * Reports a key to the plugin. Called on the UI thread.
     *
     * @param event key event
     * @return true if the plugin used the key
     */
    public boolean userKey(KeyEvent event) {
        KeyListener listener = onKey;
        return listener != null && Callbacks.get(getWindow(), () -> listener.keyChanged(event), false);
    }

    /**
     * Tells the plugin that the screen lost the focus or closed, so releases of held keys will not come. Called on the UI
     * thread.
     */
    public void userFocusLost() {
        KeyListener listener = onKey;
        if (listener != null) {
            Callbacks.run(getWindow(), listener::focusLost);
        }
    }

    private PixelScreen add(Knob knob) {
        synchronized (this) {
            knobs.add(knob);
        }
        changed();
        return this;
    }

    @GuardedBy("this")
    private void allocate(int width, int height) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("A pixel screen needs at least 1 x 1 pixels");
        }
        this.width = width;
        this.height = height;
        this.pixels = new int[Math.multiplyExact(width, height)];
        frame++;
    }

    /**
     * A round part of the background, e.g. a lamp.
     */
    public static class Part {
        public final int x;
        public final int y;
        public final int radius;

        private Part(int x, int y, int radius) {
            if (radius < 1) {
                throw new IllegalArgumentException("The radius must be at least 1 pixel");
            }
            this.x = x;
            this.y = y;
            this.radius = radius;
        }
    }

    /**
     * A round knob in the background. A switch has only the values 0 (off) and {@link #AS_IN_PICTURE} (on).
     */
    public static final class Knob extends Part {
        public static final int AS_IN_PICTURE = 50;
        private static final int MAX = 100;

        public final String name;
        public final boolean isSwitch;
        private final IntConsumer onChange; // can be null
        private volatile int value = AS_IN_PICTURE;

        private Knob(String name, int x, int y, int radius, boolean isSwitch, IntConsumer onChange) {
            super(x, y, radius);
            this.name = Objects.requireNonNull(name);
            this.isSwitch = isSwitch;
            this.onChange = onChange;
        }

        public int getValue() {
            return value;
        }
    }

    /**
     * Where a picture is copied.
     */
    @FunctionalInterface
    public interface Target {
        /**
         * Returns an array for a picture. It is called while the screen is locked, so it must be fast.
         *
         * @param width  width
         * @param height height
         * @return array of at least width × height pixels, by rows
         */
        int[] pixels(int width, int height);
    }
}
