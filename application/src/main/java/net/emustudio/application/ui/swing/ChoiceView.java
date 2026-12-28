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

import net.emustudio.application.ui.ChoiceWidget;

import javax.swing.*;
import java.util.List;

final class ChoiceView extends SwingView<ChoiceWidget<?>> {
    private final JLabel label;
    private final JComboBox<Object> combo = new JComboBox<>();
    private List<?> items = List.of();

    @SuppressWarnings("unchecked")
    ChoiceView(ChoiceWidget<?> widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new JLabel(Parts.text(widget.getLabel()));
        if (label != null) {
            label.setLabelFor(combo);
        }
        ChoiceWidget<Object> choice = (ChoiceWidget<Object>) widget;
        // The renderer of the look and feel knows its padding; it only gets the formatted text
        ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) combo.getRenderer();
        combo.setRenderer((list, value, index, selected, focused) -> renderer.getListCellRendererComponent(
                list, (value == null) ? "" : choice.format(value), index, selected, focused
        ));
        combo.addActionListener(e -> {
            if (!isUpdating()) {
                widget.userSelected(combo.getSelectedIndex());
            }
        });
    }

    @Override
    JComponent component() {
        return combo;
    }

    @Override
    JLabel label() {
        return label;
    }

    @Override
    void update() {
        List<?> newItems = widget.getItems();
        if (!newItems.equals(items)) {
            items = newItems;
            combo.setModel(new DefaultComboBoxModel<>(newItems.toArray()));
            if (combo.getParent() instanceof JToolBar) {
                combo.setMaximumSize(combo.getPreferredSize());
            }
        }
        int selected = widget.getSelectedIndex();
        if (combo.getSelectedIndex() != selected) {
            combo.setSelectedIndex(selected);
        }
        combo.repaint();
    }
}
