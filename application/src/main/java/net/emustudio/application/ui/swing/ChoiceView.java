/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ChoiceWidget;

import javax.swing.*;
import java.awt.Component;
import java.awt.event.MouseEvent;
import java.net.URL;
import java.util.List;
import java.util.Objects;

final class ChoiceView extends SwingView<ChoiceWidget<?>> {
    private static final int ICON_SIZE = 16; // does not make the combo box higher

    private final JLabel label;
    private final JComboBox<Object> combo = new JComboBox<>() {
        @Override
        public String getToolTipText(MouseEvent e) {
            String tooltip = super.getToolTipText(e);
            return (tooltip == null && getWidth() < getPreferredSize().width) ? getSelectedText() : tooltip;
        }
    };
    private List<?> items = List.of();
    private URL iconUrl;
    private Icon icon;

    @SuppressWarnings("unchecked")
    ChoiceView(ChoiceWidget<?> widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new JLabel(Parts.text(widget.getLabel()));
        if (label != null) {
            label.setLabelFor(combo);
        }
        if (widget.isInToolbar()) {
            combo.setFocusable(false);
        }
        ChoiceWidget<Object> choice = (ChoiceWidget<Object>) widget;
        combo.setRenderer(new ItemRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                          boolean focused) {
                super.getListCellRendererComponent(
                        list, (value == null) ? "" : choice.format(value), index, selected, focused
                );
                if (index < 0) {
                    setIcon(icon);
                } else if (value != null) {
                    Parts.setTooltip(this, choice.getItemTooltip(value));
                    setEnabled(choice.isEnabled(value));
                }
                return this;
            }
        });
        ToolTipManager.sharedInstance().registerComponent(combo);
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

    @SuppressWarnings("unchecked")
    private String getSelectedText() {
        Object selected = combo.getSelectedItem();
        return (selected == null) ? null : Parts.text(((ChoiceWidget<Object>) widget).format(selected));
    }

    @Override
    void update() {
        List<?> newItems = widget.getItems();
        URL newIcon = widget.isInToolbar() ? widget.getIcon() : null;
        boolean iconChanged = !Objects.equals(newIcon, iconUrl);
        if (iconChanged) {
            iconUrl = newIcon;
            icon = (newIcon == null) ? null : SwingIcons.load(newIcon, ICON_SIZE);
            if (label != null) {
                label.setText((newIcon == null) ? Parts.text(widget.getLabel()) : "");
                combo.getAccessibleContext().setAccessibleName(widget.getLabel());
            }
        }
        if (iconChanged || !newItems.equals(items)) {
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

    @Override
    String tooltip(String tooltip) {
        String text = widget.getLabel();
        if (iconUrl == null || text.isEmpty()) {
            return tooltip;
        }
        return tooltip.isEmpty() ? text : text + "\n" + tooltip;
    }
}
