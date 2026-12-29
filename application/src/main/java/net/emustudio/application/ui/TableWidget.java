/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Objects;

/**
 * A table with the content in a plugin's {@link TableModel}.
 */
@ThreadSafe
public final class TableWidget extends AbstractWidget<Table> implements Table {
    private static final Cell NO_CELL = Cell.of("");

    private final TableModel model;
    private volatile CellAction onSelect;
    private volatile CellAction onOpen;
    private volatile EditAction onEdit;

    @GuardedBy("this")
    private long updates;
    @GuardedBy("this")
    private long selections;
    @GuardedBy("this")
    private int selectedRow = -1;
    @GuardedBy("this")
    private int selectedColumn = -1;
    @GuardedBy("this")
    private boolean wholeRows;

    TableWidget(AbstractWidget<?> parent, TableModel model) {
        super(Objects.requireNonNull(parent));
        this.model = Objects.requireNonNull(model);
    }

    @Override
    public void update() {
        synchronized (this) {
            updates++;
        }
        changed();
    }

    @Override
    public Table wholeRows() {
        synchronized (this) {
            wholeRows = true;
        }
        changed();
        return this;
    }

    public synchronized boolean isWholeRows() {
        return wholeRows;
    }

    @Override
    public Table select(int row, int column) {
        if (row < 0 || row >= model.getRowCount() || column < 0 || column >= model.getColumns().size()) {
            throw new IndexOutOfBoundsException("There is no cell " + row + ", " + column);
        }
        synchronized (this) {
            selectedRow = row;
            selectedColumn = column;
            selections++;
        }
        changed();
        return this;
    }

    @Override
    public Table clearSelection() {
        synchronized (this) {
            selectedRow = -1;
            selectedColumn = -1;
            selections++;
        }
        changed();
        return this;
    }

    @Override
    public synchronized int getSelectedRow() {
        return selectedRow;
    }

    @Override
    public synchronized int getSelectedColumn() {
        return selectedColumn;
    }

    @Override
    public Table onSelect(CellAction action) {
        this.onSelect = action;
        return this;
    }

    @Override
    public Table onOpen(CellAction action) {
        this.onOpen = action;
        return this;
    }

    @Override
    public Table onEdit(EditAction action) {
        this.onEdit = action;
        return this;
    }

    /**
     * @return true if the plugin wants to know which cell is selected
     */
    public boolean hasSelectAction() {
        return onSelect != null;
    }

    /**
     * Counts calls of {@link #update()}; a view reads the model again when it changes.
     *
     * @return number of updates
     */
    public synchronized long getUpdates() {
        return updates;
    }

    /**
     * Counts selections made by the plugin; a view scrolls to the cell when it changes.
     *
     * @return number of selections
     */
    public synchronized long getSelections() {
        return selections;
    }

    public int getRowCount() {
        return Callbacks.get(getWindow(), model::getRowCount, 0);
    }

    /**
     * @return columns as the plugin describes them now
     */
    public List<Column> getColumns() {
        return Callbacks.get(getWindow(), () -> List.copyOf(model.getColumns()), List.of());
    }

    /**
     * @param row    row
     * @param column column
     * @return cell as the plugin describes it now
     */
    public Cell getCell(int row, int column) {
        return Callbacks.get(getWindow(), () -> Objects.requireNonNull(model.getCell(row, column)), NO_CELL);
    }

    /**
     * Tells whether the first column is a header of rows. It is so in a grid of values: a table with style
     * {@link Style#MONOSPACE} and selectable cells, whose first column has no title.
     *
     * @return true if cells of the first column are titles of rows, so they cannot be selected
     */
    public boolean hasRowHeader() {
        if (isWholeRows() || !getStyle().contains(Style.MONOSPACE)) {
            return false;
        }
        List<Column> columns = getColumns();
        return columns.size() > 1 && columns.get(0).getName().isEmpty();
    }

    /**
     * Tells whether the user can open cells.
     *
     * @return true if there is a callback
     */
    public boolean hasOpenAction() {
        return onOpen != null;
    }

    /**
     * Finds the check box which the keyboard changes when a cell is selected.
     *
     * @param row    selected row; -1 for none
     * @param column selected column; -1 for none
     * @return column of an editable check box, the first one of the row if whole rows are selected; -1 if there is none
     */
    public int findToggle(int row, int column) {
        if (row < 0) {
            return -1;
        }
        if (!isWholeRows()) {
            return isToggle(getColumns(), row, column) ? column : -1;
        }
        List<Column> columns = getColumns();
        for (int i = 0; i < columns.size(); i++) {
            if (isToggle(columns, row, i)) {
                return i;
            }
        }
        return -1;
    }

    private boolean isToggle(List<Column> columns, int row, int column) {
        return column >= 0 && column < columns.size() && columns.get(column).isToggle() && getCell(row, column).isEditable();
    }

    /**
     * Returns the text of a check box after the user changes it.
     *
     * @param row    row
     * @param column column with check boxes
     * @return "true" or "false"
     */
    public String getToggledText(int row, int column) {
        return String.valueOf(!Boolean.parseBoolean(getCell(row, column).getText()));
    }

    /**
     * The user edited a cell. Called on the UI thread.
     *
     * @param row    row
     * @param column column
     * @param text   new text
     * @throws IllegalArgumentException if the plugin refuses the text; the message is for the user
     */
    public void userEdited(int row, int column, String text) {
        EditAction action = onEdit;
        if (action == null) {
            throw new IllegalArgumentException("The cell cannot be changed.");
        }
        try {
            action.accept(row, column, text);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException | LinkageError e) {
            Callbacks.failed(getWindow(), e);
            throw new IllegalArgumentException("The cell cannot be changed: " + e.getMessage(), e);
        }
    }

    /**
     * The user selected a cell.
     *
     * @param row    row
     * @param column column
     */
    public void userSelected(int row, int column) {
        synchronized (this) {
            if (row == selectedRow && (column == selectedColumn || wholeRows)) {
                selectedColumn = column;
                return;
            }
            selectedRow = row;
            selectedColumn = column;
        }
        CellAction action = onSelect;
        if (action != null) {
            call(() -> action.accept(row, column));
        }
    }

    /**
     * The user opened a cell, by a double click or Enter.
     *
     * @param row    row
     * @param column column
     */
    public void userOpened(int row, int column) {
        CellAction action = onOpen;
        if (action != null) {
            call(() -> action.accept(row, column));
        }
    }
}
