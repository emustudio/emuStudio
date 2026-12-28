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
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.gui2.AbstractComponent;
import com.googlecode.lanterna.gui2.AbstractInteractableComponent;
import com.googlecode.lanterna.gui2.BasePane;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.Label;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.View;
import net.emustudio.emulib.ui.Style;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lanterna component of a widget. It is created, refreshed and disposed on the UI thread.
 * <p>
 * A change of the widget marks the view as changed, and the {@link TerminalScheduler} refreshes it in the next frame.
 *
 * @param <W> widget
 */
abstract class TerminalView<W extends AbstractWidget<?>> implements View {
    private static final Logger LOGGER = LoggerFactory.getLogger(TerminalView.class);

    protected final W widget;
    protected final TerminalScheduler scheduler;
    private final AtomicBoolean changed = new AtomicBoolean();

    private TerminalView<?> parentView;
    private boolean disposed;
    private boolean updating;
    private boolean shownEnabled = true;
    private boolean shownVisible = true;

    TerminalView(W widget, TerminalScheduler scheduler) {
        this.widget = widget;
        this.scheduler = scheduler;
    }

    /**
     * Returns the component which shows the widget.
     *
     * @return component
     */
    abstract Component component();

    /**
     * Returns the label of a control, which is shown in front of it.
     *
     * @return label; null if the widget has no label
     */
    Label label() {
        return null;
    }

    /**
     * Returns the component which gets the keyboard focus.
     *
     * @return component; null if the widget cannot have the focus
     */
    Interactable focused() {
        Component component = component();
        return (component instanceof Interactable) ? (Interactable) component : null;
    }

    /**
     * Tells whether the focused component does something with the key, so the window should not give it to the plugin.
     *
     * @param key key
     * @return true if the component uses the key
     */
    boolean usesKey(com.googlecode.lanterna.input.KeyStroke key) {
        return false;
    }

    /**
     * Copies the state of the widget to the component, except enabled, visible and style.
     */
    abstract void update();

    /**
     * Returns views inside this one.
     *
     * @return views
     */
    List<TerminalView<?>> children() {
        return List.of();
    }

    /**
     * Connects the view to the widget and shows the current state. Called once, after the components are created.
     *
     * @param parentView view of the parent widget; null for a window
     */
    final void start(TerminalView<?> parentView) {
        this.parentView = parentView;
        widget.attach(this);
        refresh();
    }

    @Override
    public final void invalidate() {
        if (changed.compareAndSet(false, true)) {
            scheduler.add(this);
        }
    }

    @Override
    public void focus() {
        scheduler.later(() -> {
            Interactable interactable = focused();
            if (disposed || interactable == null) {
                return;
            }
            BasePane pane = interactable.getBasePane();
            if (pane != null && interactable.isEnabled() && interactable.isVisible()) {
                pane.setFocusedInteractable(interactable);
            }
        });
    }

    /**
     * Shows the current state of the widget.
     */
    final void refresh() {
        if (disposed) {
            return;
        }
        changed.set(false);
        updating = true;
        try {
            update();
            applyCommon();
        } catch (RuntimeException e) {
            LOGGER.error("Could not draw a widget of window \"{}\"", widget.getWindow().getTitle(), e);
        } finally {
            updating = false;
        }
    }

    /**
     * Tells whether the view is changing its components. Listeners of the components ignore such changes, because they
     * were not made by the user.
     *
     * @return true during {@link #update()}
     */
    final boolean isUpdating() {
        return updating;
    }

    final boolean isDisposed() {
        return disposed;
    }

    /**
     * Disconnects the view from the widget.
     */
    void dispose() {
        disposed = true;
        widget.detach(this);
    }

    /**
     * Returns the hint shown while the widget has the focus.
     *
     * @return text; empty for none
     */
    String hint() {
        return widget.getTooltip();
    }

    /**
     * Tells whether the widget and all its parents are enabled.
     *
     * @return true if the user can use the widget
     */
    final boolean isShownEnabled() {
        return shownEnabled;
    }

    /**
     * Tells whether the component is shown; it is false also when the widget is hidden.
     *
     * @return true if the widget is visible
     */
    final boolean isShownVisible() {
        return shownVisible;
    }

    /**
     * Called when the widget was enabled or disabled, also by a parent.
     *
     * @param enabled true if the user can use the widget
     */
    void enabledChanged(boolean enabled) {
        Interactable focused = focused();
        if (focused instanceof AbstractInteractableComponent) {
            AbstractInteractableComponent<?> interactable = (AbstractInteractableComponent<?>) focused;
            interactable.setEnabled(enabled);
            // Lanterna draws disabled components like enabled ones
            interactable.setTheme(enabled ? null : TerminalStyles.DISABLED);
        }
    }

    /**
     * Called when a child was shown or hidden.
     */
    void childVisibilityChanged() {
    }

    /**
     * Shows the style of the widget.
     *
     * @param style styles
     */
    void applyStyle(Set<Style> style) {
    }

    /**
     * Tells whether the component should be as wide as its cell.
     *
     * @return true for containers and controls which show more text
     */
    boolean fillsWidth() {
        return false;
    }

    /**
     * Tells whether the component should be as high as its row, in a row of widgets.
     *
     * @return true for containers and scrolled lists
     */
    boolean fillsHeight() {
        return false;
    }

    /**
     * Tells how many columns the shortcut adds to the label, when it is shown.
     *
     * @return zero if the view shows no shortcut
     */
    int shortcutWidth() {
        return 0;
    }

    /**
     * Shows or hides the shortcut in the label. A toolbar hides shortcuts if they don't fit.
     *
     * @param shown whether the label shows the shortcut
     */
    void showShortcut(boolean shown) {
    }

    private void applyCommon() {
        boolean enabled = widget.isEnabled() && (parentView == null || parentView.isShownEnabled());
        if (enabled != shownEnabled) {
            shownEnabled = enabled;
            enabledChanged(enabled);
        }

        boolean visible = widget.isVisible();
        if (visible != shownVisible) {
            shownVisible = visible;
            ((AbstractComponent<?>) component()).setVisible(visible);
            if (label() != null) {
                label().setVisible(visible);
            }
            if (parentView != null) {
                parentView.childVisibilityChanged();
            }
        }

        applyStyle(widget.getStyle());
    }
}
