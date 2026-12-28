/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.ListBoxWidget;
import net.emustudio.emulib.ui.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

class ListBoxView extends TerminalView<ListBoxWidget<?>> {
    private final Grid grid;
    private List<Object> items = List.of();
    private List<String> shown = List.of();
    private long selections = -1;

    ListBoxView(ListBoxWidget<?> widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.grid = new Grid(new Grid.Model() {
            @Override
            public int getRowCount() {
                return shown.size();
            }

            @Override
            public int getColumnCount() {
                return 1;
            }

            @Override
            public String getColumnName(int column) {
                return null;
            }

            @Override
            public int getColumnLength(int column) {
                return 0;
            }

            @Override
            public String getText(int row, int column) {
                return shown.get(row);
            }

            @Override
            public Set<Style> getStyle(int row, int column) {
                return list().getItemStyle(items.get(row));
            }
        });
        grid.onSelect((row, column) -> widget.userSelected(row));
        grid.onOpen((row, column) -> widget.userOpened(row), (row, column) -> widget.hasOpenAction());
    }

    @Override
    Component component() {
        return grid;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        return grid.usesKey(key);
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    @SuppressWarnings("unchecked")
    private ListBoxWidget<Object> list() {
        return (ListBoxWidget<Object>) widget;
    }

    @Override
    String hint() {
        int row = grid.getSelectedRow();
        String itemHint = (row < 0 || row >= items.size()) ? "" : list().getItemTooltip(items.get(row));
        return itemHint.isEmpty() ? super.hint() : itemHint;
    }

    @Override
    void update() {
        items = list().getItems();
        List<String> texts = new ArrayList<>();
        for (Object item : items) {
            texts.add(list().format(item));
        }
        boolean reload = !texts.equals(shown);
        if (reload) {
            shown = List.copyOf(texts);
            grid.reload();
        } else {
            grid.invalidate(); // styles could change
        }
        long newSelections = widget.getSelections();
        if (reload || newSelections != selections) {
            grid.select(widget.getSelectedIndex(), 0, newSelections != selections);
            selections = newSelections;
        }
    }
}
