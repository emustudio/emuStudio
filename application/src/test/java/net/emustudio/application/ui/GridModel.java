/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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
    public List<Column> getColumns() {
        return IntStream.range(0, values[0].length).mapToObj(column -> {
            Column described = Column.of((column == 0) ? "" : "C" + column).length(2);
            return (column == toggleColumn) ? described.toggle() : described;
        }).collect(Collectors.toList());
    }

    @Override
    public Cell getCell(int row, int column) {
        Cell cell = Cell.of(values[row][column]).style(style.toArray(new Style[0])).choices(choices);
        return (column > 0) ? cell.editable() : cell;
    }

    public void edit(int row, int column, String text) {
        values[row][column] = text;
    }
}
