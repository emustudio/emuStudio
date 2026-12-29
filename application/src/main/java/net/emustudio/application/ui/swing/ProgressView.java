/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ProgressWidget;

import javax.swing.*;

final class ProgressView extends SwingView<ProgressWidget> {
    private static final int STEPS = 1000;

    private final JLabel label;
    private final JProgressBar bar = new JProgressBar(0, STEPS);

    ProgressView(ProgressWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new JLabel(Parts.text(widget.getLabel()));
        bar.setStringPainted(true);
    }

    @Override
    JComponent component() {
        return bar;
    }

    @Override
    JLabel label() {
        return label;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    void update() {
        boolean unknown = widget.isUnknown();
        if (bar.isIndeterminate() != unknown) {
            bar.setIndeterminate(unknown);
        }
        int value = (int) Math.round(widget.getDone() * STEPS);
        if (bar.getValue() != value) {
            bar.setValue(value);
        }
        String text = widget.getText();
        if (!text.equals(bar.getString())) {
            bar.setString(text);
        }
        boolean painted = !text.isEmpty();
        if (bar.isStringPainted() != painted) {
            bar.setStringPainted(painted);
        }
    }
}
