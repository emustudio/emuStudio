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

import net.emustudio.application.ui.ListBoxWidget;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

final class ListBoxView extends SwingView<ListBoxWidget<?>> {
    private static final String OPEN = "emustudio.open";

    private final JList<Object> list = new JList<>();
    private final JScrollPane scroll = new JScrollPane(list);
    private List<?> items;
    private long selections = -1;

    @SuppressWarnings("unchecked")
    ListBoxView(ListBoxWidget<?> widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        ListBoxWidget<Object> listBox = (ListBoxWidget<Object>) widget;
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(8);
        // The renderer of the look and feel knows its padding; it only gets the formatted text
        ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) list.getCellRenderer();
        list.setCellRenderer((l, value, index, selected, focused) -> renderer.getListCellRendererComponent(
                l, listBox.format(value), index, selected, focused
        ));
        list.addListSelectionListener(e -> {
            if (!isUpdating() && !e.getValueIsAdjusting()) {
                widget.userSelected(list.getSelectedIndex());
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int index = list.locationToIndex(e.getPoint());
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && index >= 0
                        && list.getCellBounds(index, index).contains(e.getPoint())) {
                    widget.userOpened(index);
                }
            }
        });
        list.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), OPEN);
        list.getActionMap().put(OPEN, new AbstractAction() {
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
