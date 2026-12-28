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

import net.emustudio.application.ui.SliderWidget;

import javax.swing.*;

final class SliderView extends SwingView<SliderWidget> {
    private final JLabel label;
    private final JSlider slider;

    SliderView(SliderWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new JLabel(Parts.text(widget.getLabel()));
        this.slider = new JSlider(widget.getMin(), widget.getMax(), widget.getValue());
        if (label != null) {
            label.setLabelFor(slider);
        }
        slider.addChangeListener(e -> {
            if (!isUpdating()) {
                widget.userMoved(slider.getValue());
            }
        });
    }

    @Override
    JComponent component() {
        return slider;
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
        int value = widget.getValue();
        if (slider.getValue() != value && !slider.getValueIsAdjusting()) {
            slider.setValue(value);
        }
    }
}
