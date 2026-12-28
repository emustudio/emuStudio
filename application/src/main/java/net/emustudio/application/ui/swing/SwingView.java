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
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.View;
import net.emustudio.emulib.ui.Style;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Swing component of a widget. It is created, refreshed and disposed on the Swing thread.
 * <p>
 * A change of the widget marks the view as changed, and the {@link FrameScheduler} refreshes it in the next frame.
 *
 * @param <W> widget
 */
abstract class SwingView<W extends AbstractWidget<?>> implements View {
    private static final Logger LOGGER = LoggerFactory.getLogger(SwingView.class);

    protected final W widget;
    protected final FrameScheduler scheduler;
    private final AtomicBoolean changed = new AtomicBoolean();

    private SwingView<?> parentView;
    private boolean disposed;
    private boolean updating;
    private boolean shownEnabled = true;
    private Font baseFont;
    private Color baseColor;

    SwingView(W widget, FrameScheduler scheduler) {
        this.widget = widget;
        this.scheduler = scheduler;
    }

    /**
     * Returns the component which shows the widget.
     *
     * @return component
     */
    abstract JComponent component();

    /**
     * Returns the label of a control, which is shown in front of it.
     *
     * @return label; null if the widget has no label
     */
    JLabel label() {
        return null;
    }

    /**
     * Returns the component which shows the text, for styles.
     *
     * @return component
     */
    JComponent styled() {
        return component();
    }

    /**
     * Returns the component which gets the keyboard focus.
     *
     * @return component
     */
    JComponent focused() {
        return component();
    }

    /**
     * Copies the state of the widget to the component, except tooltip, enabled, visible and style.
     */
    abstract void update();

    /**
     * Connects the view to the widget and shows the current state. Called once, after the components are created.
     *
     * @param parentView view of the parent widget; null for a window
     */
    final void start(SwingView<?> parentView) {
        this.parentView = parentView;
        baseFont = styled().getFont();
        baseColor = styled().getForeground();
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
        SwingUtilities.invokeLater(() -> {
            if (!disposed) {
                focused().requestFocusInWindow();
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
     * Returns the tooltip shown by the view.
     *
     * @param tooltip tooltip of the widget
     * @return text; empty for none
     */
    String tooltip(String tooltip) {
        return tooltip;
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
     * Called when the widget was enabled or disabled, also by a parent.
     */
    void enabledChanged() {
    }

    private void applyCommon() {
        String tooltip = tooltip(widget.getTooltip());
        String tooltipOrNull = tooltip.isEmpty() ? null : Parts.text(tooltip);
        setTooltip(component(), tooltipOrNull);
        if (label() != null) {
            setTooltip(label(), tooltipOrNull);
        }

        boolean enabled = widget.isEnabled() && (parentView == null || parentView.isShownEnabled());
        if (enabled != shownEnabled || enabled != component().isEnabled()) {
            shownEnabled = enabled;
            component().setEnabled(enabled);
            if (label() != null) {
                label().setEnabled(enabled);
            }
            enabledChanged();
        }

        boolean visible = widget.isVisible();
        if (component().isVisible() != visible) {
            component().setVisible(visible);
            if (label() != null) {
                label().setVisible(visible);
            }
        }

        applyStyle(widget.getStyle());
    }

    /**
     * Shows the style of the widget.
     *
     * @param style styles
     */
    void applyStyle(Set<Style> style) {
        SwingStyles.apply(styled(), baseFont, baseColor, style);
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

    private static void setTooltip(JComponent component, String tooltip) {
        if (!java.util.Objects.equals(component.getToolTipText(), tooltip)) {
            component.setToolTipText(tooltip);
        }
    }
}
