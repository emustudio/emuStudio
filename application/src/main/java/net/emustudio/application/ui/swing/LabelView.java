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

import net.emustudio.application.ui.LabelWidget;

import javax.swing.*;

final class LabelView extends SwingView<LabelWidget> {
    private final JLabel label = new JLabel();

    LabelView(LabelWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    JComponent component() {
        return label;
    }

    @Override
    void update() {
        String text = Parts.text(widget.getText());
        if (!text.equals(label.getText())) {
            label.setText(text);
        }
    }
}
