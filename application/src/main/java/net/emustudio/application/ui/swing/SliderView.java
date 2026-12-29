/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
