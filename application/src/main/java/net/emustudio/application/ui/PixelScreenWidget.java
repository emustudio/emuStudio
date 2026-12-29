/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.PixelScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;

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
    private PixelScreenLook look = PixelScreenLook.NONE;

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
        ScreenBackground background = new ScreenBackground(image, x, y, width, height);
        changeLook(old -> old.withBackground(background));
        layoutChanged();
        return this;
    }

    @Override
    public PixelScreen knob(String name, int x, int y, int radius, IntConsumer onChange) {
        return addKnob(name, x, y, radius, false, PixelScreenLook.Knob.MIDDLE, Objects.requireNonNull(onChange));
    }

    @Override
    public PixelScreen knobSwitch(String name, int x, int y, int radius, Consumer<Boolean> onChange) {
        Objects.requireNonNull(onChange);
        return addKnob(name, x, y, radius, true, PixelScreenLook.Knob.ON,
                value -> onChange.accept(value == PixelScreenLook.Knob.ON));
    }

    @Override
    public PixelScreen lamp(int x, int y, int radius, boolean on) {
        PixelScreenLook.Lamp lamp = new PixelScreenLook.Lamp(x, y, radius, on);
        changeLook(old -> old.withLamp(lamp));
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
     * @return the current look; the same object as before if it did not change
     */
    public synchronized PixelScreenLook getLook() {
        return look;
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
     * The user turned a knob or a switch. Called on the UI thread.
     *
     * @param index index of the knob in {@link PixelScreenLook#knobs}
     * @param value new value; it is moved to the range 0 to 100
     */
    public void userTurn(int index, int value) {
        int newValue = Math.max(PixelScreenLook.Knob.OFF, Math.min(PixelScreenLook.Knob.ON, value));
        PixelScreenLook.Knob knob = getLook().knobs.get(index);
        if (knob.value != newValue) {
            changeLook(old -> old.withValue(index, newValue));
            call(() -> knob.onChange.accept(newValue));
        }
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
     * Tells the plugin that the screen got the focus. Called on the UI thread.
     */
    public void userFocusGained() {
        KeyListener listener = onKey;
        if (listener != null) {
            Callbacks.run(getWindow(), listener::focusGained);
        }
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

    private PixelScreen addKnob(String name, int x, int y, int radius, boolean isSwitch, int value, IntConsumer onChange) {
        PixelScreenLook.Knob knob = new PixelScreenLook.Knob(
                Objects.requireNonNull(name), x, y, radius, isSwitch, value, onChange
        );
        changeLook(old -> old.withKnob(knob));
        return this;
    }

    private void changeLook(UnaryOperator<PixelScreenLook> change) {
        synchronized (this) {
            look = change.apply(look);
        }
        changed();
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
