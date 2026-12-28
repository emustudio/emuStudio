/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ListBoxWidget;
import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import javax.swing.border.Border;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Set;

final class ListBoxView extends SwingView<ListBoxWidget<?>> {
    private static final Border PADDING = BorderFactory.createEmptyBorder(1, 4, 1, 4);
    private static final String OPEN = "emustudio.open";
    private static final int MAX_VISIBLE_ROWS = 8;
    private static final int EMPTY_VISIBLE_ROWS = 4;

    private final JList<Object> list = new JList<>();
    private final JScrollPane scroll = new JScrollPane(list);
    private List<?> items;
    private long selections = -1;

    @SuppressWarnings("unchecked")
    ListBoxView(ListBoxWidget<?> widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        ListBoxWidget<Object> listBox = (ListBoxWidget<Object>) widget;
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        int count = widget.getItems().size();
        list.setVisibleRowCount((count == 0) ? EMPTY_VISIBLE_ROWS : Math.max(2, Math.min(count, MAX_VISIBLE_ROWS)));
        // The renderer of the look and feel knows its padding; it only gets the formatted text
        ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) list.getCellRenderer();
        list.setCellRenderer((l, value, index, selected, focused) -> {
            Component item = renderer.getListCellRendererComponent(
                    l, listBox.format(value), index, selected, focused
            );
            ((JComponent) item).setBorder(PADDING); // some looks move only the text of the focused item
            Set<Style> style = listBox.getItemStyle(value);
            if (!style.isEmpty()) {
                item.setFont(SwingStyles.font(item.getFont(), style));
                if (!selected) {
                    item.setForeground(SwingStyles.foreground(item.getForeground(), style));
                }
            }
            Parts.setTooltip(item, listBox.getItemTooltip(value));
            return item;
        });
        list.addListSelectionListener(e -> {
            if (!isUpdating() && !e.getValueIsAdjusting()) {
                widget.userSelected(list.getSelectedIndex());
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int index = list.locationToIndex(e.getPoint());
                if (e.getClickCount() == (widget.isOpenOnClick() ? 1 : 2) && SwingUtilities.isLeftMouseButton(e) && index >= 0
                        && list.getCellBounds(index, index).contains(e.getPoint())) {
                    widget.userOpened(index);
                }
            }
        });
        list.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), OPEN);
        list.getActionMap().put(OPEN, new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return widget.hasOpenAction(); // otherwise Enter presses the main button of the window
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                int index = list.getSelectedIndex();
                if (index >= 0) {
                    widget.userOpened(index);
                }
            }
        });
    }

    @Override
    JComponent component() {
        return scroll;
    }

    @Override
    JComponent styled() {
        return list;
    }

    @Override
    JComponent focused() {
        return list;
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
        List<?> newItems = widget.getItems();
        boolean changed = !newItems.equals(items);
        if (changed) {
            items = newItems;
            list.setListData(newItems.toArray());
        }
        long newSelections = widget.getSelections();
        if (changed || newSelections != selections) {
            selections = newSelections;
            int index = widget.getSelectedIndex();
            if (index < 0) {
                list.clearSelection();
            } else {
                list.setSelectedIndex(index);
                list.ensureIndexIsVisible(index);
            }
        }
        list.repaint();
    }
}
