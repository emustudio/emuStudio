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
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.ActionListBox;
import com.googlecode.lanterna.gui2.Button;
import com.googlecode.lanterna.gui2.EmptySpace;
import com.googlecode.lanterna.gui2.GridLayout;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.gui2.Panel;
import com.googlecode.lanterna.gui2.WindowBasedTextGUI;
import com.googlecode.lanterna.gui2.dialogs.DialogWindow;

import java.util.List;

/**
 * Asks for one item of a list. Enter chooses the selected one, Escape cancels.
 *
 * @param <T> type of items, which are shown by {@link Object#toString()}
 */
final class ChoiceDialog<T> extends DialogWindow {
    private T result;

    /**
     * @param title       title
     * @param description text above the list; may be empty
     * @param items       items
     * @param initial     index of the item selected at first
     * @param maxRows     the longest list which is shown whole; a longer one scrolls
     */
    ChoiceDialog(String title, String description, List<T> items, int initial, int maxRows) {
        super(title);
        ActionListBox list = new ActionListBox();
        for (T item : items) {
            list.addItem(item.toString(), () -> {
                result = item;
                close();
            });
        }
        list.setSelectedIndex(initial);
        if (items.size() > maxRows) {
            list.setPreferredSize(new TerminalSize(list.getPreferredSize().getColumns() + 1, maxRows));
        }

        Panel content = new Panel(new GridLayout(1).setLeftMarginSize(1).setRightMarginSize(1));
        if (!description.isEmpty()) {
            content.addComponent(new Label(description));
            content.addComponent(new EmptySpace(TerminalSize.ONE));
        }
        content.addComponent(list, GridLayout.createHorizontallyFilledLayoutData(1));
        content.addComponent(new EmptySpace(TerminalSize.ONE));
        content.addComponent(new Button("Cancel", this::close), GridLayout.createLayoutData(
                GridLayout.Alignment.END, GridLayout.Alignment.CENTER, false, false
        ));
        setComponent(content);
        setCloseWindowWithEscape(true);
    }

    @Override
    public T showDialog(WindowBasedTextGUI textGUI) {
        result = null;
        super.showDialog(textGUI);
        return result;
    }
}
