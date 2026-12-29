/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ImageWidget;
import net.emustudio.application.ui.PixelScreenWidget;
import net.emustudio.application.ui.TextScreenWidget;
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
    private Dimension addedSize = new Dimension(); // how much the window grew when this was shown
    private double addedAtScale = 1; // see pictureScale()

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
        readBaseLook();
        widget.attach(this);
        refresh();
        styled().addPropertyChangeListener("UI", e -> lookChanged());
    }

    /**
     * Shows the style again, because the look and feel was changed.
     */
    private void lookChanged() {
        if (!disposed) {
            readBaseLook();
            applyStyle(widget.getStyle());
        }
    }

    private void readBaseLook() {
        baseFont = styled().getFont();
        baseColor = styled().getForeground();
    }

    @Override
    public final void invalidate() {
        if (changed.compareAndSet(false, true)) {
            scheduler.add(this);
        }
    }

    @Override
    public void focus() {
        // The component can get the focus only if it is already visible and enabled
        scheduler.afterChanges(() -> {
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
            showComponent(visible);
            if (label() != null) {
                label().setVisible(visible);
            }
        }

        applyStyle(widget.getStyle());
    }

    /**
     * Shows or hides the component. If it is next to a growing screen, e.g. an on-screen keyboard, the window changes its
     * size and the screen keeps its own.
     */
    private void showComponent(boolean visible) {
        DockPane pane = DockPane.of(component());
        SwingWindow window = (pane == null || !isNextToScreen()) ? null : pane.getHost();
        if (window == null) {
            component().setVisible(visible);
            return;
        }
        int before = pane.getPreferredSize().height;
        double scale = pictureScale();
        component().setVisible(visible);
        if (visible) {
            Dimension preferred = pane.getPreferredSize();
            int scaledBy = (int) Math.round((scale - 1) * component().getPreferredSize().height);
            addedSize = window.addSize(
                    Math.max(0, preferred.width - window.widthOf(pane)), preferred.height - before + scaledBy
            );
            addedAtScale = pictureScale();
        } else {
            window.addSize(-addedSize.width, -(int) Math.round(addedSize.height * scale / addedAtScale));
            addedSize = new Dimension();
        }
    }

    /**
     * @return scale of the picture which is scaled together with this one; 1 if there is none
     */
    private double pictureScale() {
        if (widget.isGrow() && isScaledPicture() && parentView instanceof ContainerView) {
            for (SwingView<?> view : ((ContainerView) parentView).getChildren()) {
                JComponent other = view.component();
                if (view != this && view.widget.isGrow() && view.isScaledPicture() && other.getHeight() > 0) {
                    return (double) other.getHeight() / other.getPreferredSize().height;
                }
            }
        }
        return 1;
    }

    private boolean isNextToScreen() {
        return parentView != null && parentView.widget instanceof AbstractContainer
                && ((AbstractContainer<?>) parentView.widget).getChildren().stream()
                .anyMatch(w -> w != widget && w.isGrow() && isScreen(w));
    }

    private static boolean isScreen(AbstractWidget<?> widget) {
        return widget instanceof PixelScreenWidget || widget instanceof TextScreenWidget
                || (widget instanceof ImageWidget && ((ImageWidget) widget).hasScreen());
    }

    /**
     * Shows the style of the widget.
     *
     * @param style styles
     */
    void applyStyle(Set<Style> style) {
        Color panelText = Parts.panelText(widget);
        boolean onPanel = panelText != null && (styled() instanceof JLabel || styled() instanceof JCheckBox);
        SwingStyles.apply(styled(), baseFont, onPanel ? panelText : baseColor, style);
        if (label() != null && panelText != null) {
            label().setForeground(panelText);
        }
    }

    /**
     * Tells whether the component shows a picture which is scaled with it and keeps its proportions.
     *
     * @return true for scaled pictures
     */
    boolean isScaledPicture() {
        return false;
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
     * Returns where the text of the component starts, so that a text below it can start at the same place.
     *
     * @return distance from the left side of the component in pixels
     */
    int textIndent() {
        return 0;
    }

    private static void setTooltip(JComponent component, String tooltip) {
        if (!java.util.Objects.equals(component.getToolTipText(), tooltip)) {
            component.setToolTipText(tooltip);
        }
    }
}
