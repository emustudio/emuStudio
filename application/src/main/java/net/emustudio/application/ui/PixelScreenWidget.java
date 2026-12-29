/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.PixelScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * A screen of pixels. It keeps only the last picture.
 */
@ThreadSafe
public final class PixelScreenWidget extends AbstractWidget<PixelScreen> implements PixelScreen {
    private volatile KeyListener onKey;
    private volatile Consumer<Boolean> onFocus;

    @GuardedBy("this")
    private int width;
    @GuardedBy("this")
    private int height;
    @GuardedBy("this")
    private int[] pixels;
    @GuardedBy("this")
    private long frame;

    PixelScreenWidget(AbstractWidget<?> parent, int width, int height) {
        super(Objects.requireNonNull(parent));
        if (!getWindow().getDisplay().canShowWindows()) {
            throw new UnsupportedOperationException("A pixel screen needs a graphical or text interface");
        }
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
    public PixelScreen onKey(KeyListener listener) {
        this.onKey = listener;
        return this;
    }

    @Override
    public PixelScreen onFocus(Consumer<Boolean> action) {
        this.onFocus = action;
        return this;
    }

    public synchronized int getWidth() {
        return width;
    }

    public synchronized int getHeight() {
        return height;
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
     * Tells the plugin that the screen got the focus. Called on the UI thread.
     */
    public void userFocusGained() {
        focusChanged(true);
    }

    /**
     * Tells the plugin that the screen lost the focus or closed, so releases of held keys will not come. Called on the UI
     * thread.
     */
    public void userFocusLost() {
        focusChanged(false);
    }

    private void focusChanged(boolean focused) {
        Consumer<Boolean> action = onFocus;
        if (action != null) {
            call(() -> action.accept(focused));
        }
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
