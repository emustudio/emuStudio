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
