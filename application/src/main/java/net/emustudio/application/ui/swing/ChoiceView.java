/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ChoiceWidget;

import javax.swing.*;
import java.awt.*;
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
        combo.setRenderer((list, value, index, selected, focused) -> {
            Component item = renderer.getListCellRendererComponent(
                    list, (value == null) ? "" : choice.format(value), index, selected, focused
            );
            if (index >= 0 && value != null) {
                Parts.setTooltip(item, choice.getItemTooltip(value));
                item.setEnabled(choice.isEnabled(value));
            }
            return item;
        });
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
