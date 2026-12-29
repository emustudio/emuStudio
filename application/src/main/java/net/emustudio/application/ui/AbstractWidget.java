/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Widget;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * A widget as the plugin describes it. It keeps its state while its window is closed.
 * <p>
 * Any thread can change it; the state is guarded by the monitor of the widget. A change tells the {@link View}, if there
 * is one. Methods named {@code user…} are for the view: they report what the user did, on the UI thread, without telling
 * the view back, and they call the callbacks of the plugin.
 *
 * @param <W> type of the widget
 */
@ThreadSafe
public abstract class AbstractWidget<W extends Widget<W>> implements Widget<W> {
    private final AbstractWidget<?> parent;
    private volatile View view;

    @GuardedBy("this")
    private boolean grow;
    @GuardedBy("this")
    private Set<Style> style = Set.of();
    @GuardedBy("this")
    private String tooltip = "";
    @GuardedBy("this")
    private boolean enabled = true;
    @GuardedBy("this")
    private boolean visible = true;

    /**
     * @param parent widget which holds this one; null only for a window
     */
    protected AbstractWidget(AbstractWidget<?> parent) {
        this.parent = parent;
    }

    @Override
    public W grow() {
        synchronized (this) {
            grow = true;
        }
        layoutChanged();
        return self();
    }

    @Override
    public W style(Style... styles) {
        Set<Style> newStyle = (styles.length == 0)
                ? Set.of()
                : Collections.unmodifiableSet(EnumSet.copyOf(Arrays.asList(styles)));
        synchronized (this) {
            style = newStyle;
        }
        changed();
        return self();
    }

    @Override
    public W tooltip(String text) {
        Objects.requireNonNull(text);
        synchronized (this) {
            tooltip = text;
        }
        changed();
        return self();
    }

    @Override
    public W enabled(boolean enabled) {
        synchronized (this) {
            this.enabled = enabled;
        }
        changed();
        return self();
    }

    @Override
    public W visible(boolean visible) {
        synchronized (this) {
            this.visible = visible;
        }
        layoutChanged();
        return self();
    }

    @Override
    public void focus() {
        View current = view;
        if (current != null) {
            current.focus();
        }
    }

    public synchronized boolean isGrow() {
        return grow;
    }

    public synchronized Set<Style> getStyle() {
        return style;
    }

    public synchronized String getTooltip() {
        return tooltip;
    }

    public synchronized boolean isEnabled() {
        return enabled;
    }

    public synchronized boolean isVisible() {
        return visible;
    }

    /**
     * Returns the widget which holds this one.
     *
     * @return parent; null for a window
     */
    public AbstractWidget<?> getParent() {
        return parent;
    }

    /**
     * Returns the window of this widget.
     *
     * @return window
     */
    public WindowWidget getWindow() {
        return parent.getWindow();
    }

    /**
     * Connects a view. Called by the display on the UI thread, before the view reads the widget.
     *
     * @param view view
     */
    public void attach(View view) {
        this.view = Objects.requireNonNull(view);
    }

    /**
     * Disconnects a view. Nothing happens if another view is connected.
     *
     * @param view view
     */
    public void detach(View view) {
        if (this.view == view) {
            this.view = null;
        }
    }

    /**
     * Tells the view that the widget changed.
     */
    protected final void changed() {
        View current = view;
        if (current != null) {
            current.invalidate();
        }
    }

    /**
     * Tells the view and the view of the parent that the widget changed, because the change moves other widgets.
     */
    protected final void layoutChanged() {
        changed();
        if (parent != null) {
            parent.childLayoutChanged();
        }
    }

    /**
     * Called when a change of a widget inside this one moves other widgets.
     */
    void childLayoutChanged() {
        changed();
    }

    /**
     * Runs a callback of the plugin; a failure is logged.
     *
     * @param callback callback; nothing happens if it is null
     */
    protected final void call(Runnable callback) {
        Callbacks.run(getWindow(), callback);
    }

    @SuppressWarnings("unchecked")
    protected final W self() {
        return (W) this;
    }
}
