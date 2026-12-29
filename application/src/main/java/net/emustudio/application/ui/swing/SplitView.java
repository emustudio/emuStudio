/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.SplitWidget;

import javax.swing.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

/**
 * Two panels with a divider. The divider is moved by the ratio when the split pane gets its size.
 */
final class SplitView extends SwingView<SplitWidget> {
    private final JSplitPane split;
    private final ContainerView first;
    private final ContainerView second;
    private double ratio = -1;
    private boolean moving;

    SplitView(SplitWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.first = new ContainerView(widget.getFirst(), scheduler);
        this.second = new ContainerView(widget.getSecond(), scheduler);
        this.split = new JSplitPane(
                widget.isSideBySide() ? JSplitPane.HORIZONTAL_SPLIT : JSplitPane.VERTICAL_SPLIT,
                true, first.component(), second.component()
        );
        split.setBorder(BorderFactory.createEmptyBorder());
        split.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> {
            int size = space();
            boolean placed = (int) e.getOldValue() >= 0; // otherwise Swing places the divider for the first time
            if (!isUpdating() && !moving && placed && size > 0) {
                // Resizes keep the user's ratio, and plugin changes are compared with it
                ratio = Math.max(0, Math.min(1, split.getDividerLocation() / (double) size));
                widget.userMoved(ratio);
            }
        });
        split.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                moveDivider();
            }
        });
    }

    @Override
    JComponent component() {
        return split;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    @Override
    void update() {
        if (ratio < 0) {
            first.start(this);
            second.start(this);
        }
        double newRatio = widget.getRatio();
        if (newRatio != ratio) {
            ratio = newRatio;
            split.setResizeWeight(newRatio);
            moveDivider();
        }
    }

    @Override
    void enabledChanged() {
        first.refresh();
        second.refresh();
    }

    @Override
    void dispose() {
        super.dispose();
        first.dispose();
        second.dispose();
    }

    private void moveDivider() {
        if (space() > 0 && ratio >= 0) {
            moving = true;
            try {
                split.setDividerLocation((int) Math.round(space() * ratio));
            } finally {
                moving = false;
            }
        }
    }

    private int space() {
        int size = (split.getOrientation() == JSplitPane.HORIZONTAL_SPLIT) ? split.getWidth() : split.getHeight();
        return size - split.getDividerSize();
    }
}
