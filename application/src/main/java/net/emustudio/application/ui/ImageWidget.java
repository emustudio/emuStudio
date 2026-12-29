/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Slider;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Toggle;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A picture, which can have widgets inside.
 */
@ThreadSafe
public final class ImageWidget extends AbstractWidget<Image> implements Image {
    @GuardedBy("this")
    private URL image; // null if only screens are shown
    @GuardedBy("this")
    private int width; // 0 if the picture has its own size
    @GuardedBy("this")
    private int height;
    @GuardedBy("this")
    private final Map<State, URL> states = new EnumMap<>(State.class);
    @GuardedBy("this")
    private final List<Part> parts = new ArrayList<>();

    ImageWidget(AbstractWidget<?> parent, URL image) {
        super(Objects.requireNonNull(parent));
        this.image = Objects.requireNonNull(image);
    }

    @Override
    public Image image(URL image) {
        return changeImage(Objects.requireNonNull(image));
    }

    @Override
    public Image noImage() {
        return changeImage(null);
    }

    @Override
    public Image size(int width, int height) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("The size must be at least 1 x 1 pixels");
        }
        synchronized (this) {
            this.width = width;
            this.height = height;
        }
        layoutChanged();
        return this;
    }

    @Override
    public Image state(State state, URL image) {
        Objects.requireNonNull(image);
        synchronized (this) {
            states.put(state, image);
        }
        changed();
        return this;
    }

    @Override
    public Button button(Area area, String text, Runnable action) {
        return add(area, new ButtonWidget(this, text, action));
    }

    @Override
    public Toggle toggle(Area area, String text) {
        return add(area, new ToggleWidget(this, ToggleWidget.requireText(text), true));
    }

    @Override
    public Slider slider(Area area, String text, int min, int max) {
        return add(area, new SliderWidget(this, ToggleWidget.requireText(text), min, max));
    }

    @Override
    public Lamp lamp(Area area, String text) {
        return add(area, new LampWidget(this, ToggleWidget.requireText(text)));
    }

    @Override
    public TextScreen textScreen(Area area, int columns, int rows) {
        return add(area, new TextScreenWidget(this, columns, rows));
    }

    @Override
    public PixelScreen pixelScreen(Area area, int width, int height) {
        return add(area, new PixelScreenWidget(this, width, height));
    }

    /**
     * @return picture; null if only screens are shown
     */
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
     * @param state state of a part
     * @return picture with parts in that state; null if there is none
     */
    public synchronized URL getImage(State state) {
        return states.get(state);
    }

    /**
     * @return widgets inside, in the order in which they were added
     */
    public synchronized List<Part> getParts() {
        return List.copyOf(parts);
    }

    /**
     * Tells whether there is a screen in the picture.
     *
     * @return true for a picture with a text or pixel screen
     */
    public boolean hasScreen() {
        return getParts().stream().anyMatch(Part::isScreen);
    }

    /**
     * The size of the picture depends on its screens, so it can move other widgets too.
     */
    @Override
    void childLayoutChanged() {
        layoutChanged();
    }

    private Image changeImage(URL newImage) {
        boolean layoutChanged;
        synchronized (this) {
            layoutChanged = (image == null) != (newImage == null);
            image = newImage;
        }
        if (layoutChanged) {
            layoutChanged();
        } else {
            changed();
        }
        return this;
    }

    private <T extends AbstractWidget<?>> T add(Area area, T widget) {
        Part part = new Part(area, widget);
        synchronized (this) {
            parts.add(part);
        }
        layoutChanged();
        return widget;
    }

    /**
     * A widget in the picture.
     */
    @Immutable
    public static final class Part {
        public final Area area;
        public final AbstractWidget<?> widget;

        private Part(Area area, AbstractWidget<?> widget) {
            this.area = Objects.requireNonNull(area);
            this.widget = widget;
        }

        public boolean isScreen() {
            return widget instanceof TextScreenWidget || widget instanceof PixelScreenWidget;
        }
    }
}
