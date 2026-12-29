/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;

import java.util.List;
import java.util.Set;

/**
 * Two rows with titles "r0" and "r1", and two editable values in each.
 */
public final class GridModel implements TableModel {
    public final String[][] values = {{"r0", "a", "b"}, {"r1", "c", "d"}};
    public volatile Set<Style> style = Set.of();
    public volatile List<String> choices = List.of();
    public volatile int toggleColumn = -1;

    @Override
    public int getRowCount() {
        return values.length;
    }

    @Override
    public int getColumnCount() {
        return values[0].length;
    }

    @Override
    public String getColumnName(int column) {
        return (column == 0) ? "" : "C" + column;
    }

    @Override
    public int getColumnLength(int column) {
        return 2;
    }

    @Override
    public String getText(int row, int column) {
        return values[row][column];
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        return style;
    }

    @Override
    public boolean isEditable(int row, int column) {
        return column > 0;
    }

    @Override
    public List<String> getChoices(int row, int column) {
        return choices;
    }

    @Override
    public boolean isToggle(int column) {
        return column == toggleColumn;
    }

    @Override
    public void setText(int row, int column, String text) {
        values[row][column] = text;
    }
}
