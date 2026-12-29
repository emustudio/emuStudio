/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.TableModel;

import java.util.List;
import java.util.function.BiFunction;

/**
 * Table with a fixed number of rows. Cells come from a function of a row and a column.
 */
public final class CellsModel implements TableModel {
    private final int rowCount;
    private final List<Column> columns;
    private final BiFunction<Integer, Integer, Cell> cells;

    public CellsModel(int rowCount, List<Column> columns, BiFunction<Integer, Integer, Cell> cells) {
        this.rowCount = rowCount;
        this.columns = columns;
        this.cells = cells;
    }

    @Override
    public int getRowCount() {
        return rowCount;
    }

    @Override
    public List<Column> getColumns() {
        return columns;
    }

    @Override
    public Cell getCell(int row, int column) {
        return cells.apply(row, column);
    }
}
