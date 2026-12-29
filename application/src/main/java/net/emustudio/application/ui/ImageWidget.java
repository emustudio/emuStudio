/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Image;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A picture, which can have keys.
 */
@ThreadSafe
public final class ImageWidget extends AbstractWidget<Image> implements Image {
    @GuardedBy("this")
    private URL image;
    @GuardedBy("this")
    private int width; // 0 if the picture has its own size
    @GuardedBy("this")
    private int height;
    @GuardedBy("this")
    private URL hoveredImage;
    @GuardedBy("this")
    private URL pressedImage;
    @GuardedBy("this")
    private final List<Key> keys = new ArrayList<>();
    @GuardedBy("this")
    private final Set<Key> locked = new HashSet<>();
    @GuardedBy("this")
    private Set<String> pressed = Set.of(); // names of keys pressed by the program

    ImageWidget(AbstractWidget<?> parent, URL image) {
        super(Objects.requireNonNull(parent));
        this.image = Objects.requireNonNull(image);
    }

    @Override
    public Image image(URL image) {
        Objects.requireNonNull(image);
        synchronized (this) {
            this.image = image;
        }
        changed();
        return this;
    }

    @Override
    public Image size(int width, int height) {
        checkSize(width, height);
        synchronized (this) {
            this.width = width;
            this.height = height;
        }
        layoutChanged();
        return this;
    }

    @Override
    public Image keyImages(URL hovered, URL pressed) {
        Objects.requireNonNull(hovered);
        Objects.requireNonNull(pressed);
        synchronized (this) {
            this.hoveredImage = hovered;
            this.pressedImage = pressed;
        }
        changed();
        return this;
    }

    @Override
    public Image key(String name, int x, int y, int width, int height, Consumer<Boolean> onChange) {
        return addKey(new Key(name, x, y, width, height, false, onChange));
    }

    @Override
    public Image lockingKey(String name, int x, int y, int width, int height, Consumer<Boolean> onChange) {
        return addKey(new Key(name, x, y, width, height, true, onChange));
    }

    @Override
    public Image releaseKeys() {
        synchronized (this) {
            locked.clear();
        }
        changed();
        return this;
    }

    @Override
    public Image pressedKeys(Set<String> names) {
        Set<String> newPressed = Set.copyOf(names);
        synchronized (this) {
            for (String name : newPressed) {
                if (keys.stream().noneMatch(key -> key.name.equals(name))) {
                    throw new IllegalArgumentException("The picture does not have key " + name);
                }
            }
            if (newPressed.equals(pressed)) {
                return this; // the host repeats held keys
            }
            pressed = newPressed;
        }
        changed();
        return this;
    }

    public synchronized URL getImage() {
        return image;
    }

    /**
     * @return width of the shown picture; 0 if it has its own size
     */
    public synchronized int getWidth() {
        return width;
    }

    /**
     * @return height of the shown picture; 0 if it has its own size
     */
    public synchronized int getHeight() {
        return height;
    }

    /**
     * @return picture with keys under the mouse; null if there is none
     */
    public synchronized URL getHoveredImage() {
        return hoveredImage;
    }

    /**
     * @return picture with pressed keys; null if there is none
     */
    public synchronized URL getPressedImage() {
        return pressedImage;
    }

    /**
     * @return keys in the order in which they were added
     */
    public synchronized List<Key> getKeys() {
        return List.copyOf(keys);
    }

    /**
     * Tells whether a key stays pressed after a click.
     *
     * @param key key
     * @return true if it is pressed
     */
    public synchronized boolean isLocked(Key key) {
        return locked.contains(key);
    }

    /**
     * Tells whether the program shows a key as pressed.
     *
     * @param key key
     * @return true if it is pressed
     */
    public synchronized boolean isPressed(Key key) {
        return pressed.contains(key.name);
    }

    /**
     * The user pressed or released a key. Called on the UI thread.
     *
     * @param key  key
     * @param down true if the key was pressed
     */
    public void userKey(Key key, boolean down) {
        if (key.locking) {
            synchronized (this) {
                if (down) {
                    locked.add(key);
                } else {
                    locked.remove(key);
                }
            }
        }
        call(() -> key.onChange.accept(down));
    }

    private Image addKey(Key key) {
        synchronized (this) {
            keys.add(key);
        }
        changed();
        return this;
    }

    private static void checkSize(int width, int height) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("The size must be at least 1 x 1 pixels");
        }
    }

    /**
     * A key in the picture.
     */
    @Immutable
    public static final class Key {
        public final String name;
        public final int x;
        public final int y;
        public final int width;
        public final int height;
        public final boolean locking;
        private final Consumer<Boolean> onChange;

        private Key(String name, int x, int y, int width, int height, boolean locking, Consumer<Boolean> onChange) {
            checkSize(width, height);
            this.name = Objects.requireNonNull(name);
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.locking = locking;
            this.onChange = Objects.requireNonNull(onChange);
        }
    }
}
