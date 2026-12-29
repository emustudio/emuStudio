/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A table with the content in a plugin's {@link TableModel}.
 */
@ThreadSafe
public final class TableWidget extends AbstractWidget<Table> implements Table {
    private final TableModel model;
    private volatile CellAction onSelect;
    private volatile CellAction onOpen;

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
        if (row < 0 || row >= model.getRowCount() || column < 0 || column >= model.getColumnCount()) {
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

    public int getColumnCount() {
        return Callbacks.get(getWindow(), model::getColumnCount, 0);
    }

    public String getColumnName(int column) {
        return Callbacks.get(getWindow(), () -> model.getColumnName(column), "");
    }

    public int getColumnLength(int column) {
        return Callbacks.get(getWindow(), () -> model.getColumnLength(column), 0);
    }

    /**
     * Tells whether the first column is a header of rows. It is so in a grid of values: a table with style
     * {@link Style#MONOSPACE} and selectable cells, whose first column has no title.
     *
     * @return true if cells of the first column are titles of rows, so they cannot be selected
     */
    public boolean hasRowHeader() {
        return !isWholeRows() && getStyle().contains(Style.MONOSPACE) && getColumnCount() > 1 && getColumnName(0).isEmpty();
    }

    public String getText(int row, int column) {
        return Callbacks.get(getWindow(), () -> model.getText(row, column), "");
    }

    /**
     * Tells whether the user can open cells.
     *
     * @return true if there is a callback
     */
    public boolean hasOpenAction() {
        return onOpen != null;
    }

    public boolean isNumeric(int column) {
        return Callbacks.get(getWindow(), () -> model.isNumeric(column), false);
    }

    public String getTooltip(int row, int column) {
        return Callbacks.get(getWindow(), () -> model.getTooltip(row, column), "");
    }

    public Set<Style> getStyle(int row, int column) {
        return Callbacks.get(getWindow(), () -> model.getStyle(row, column), Set.of());
    }

    public boolean isEditable(int row, int column) {
        return Callbacks.get(getWindow(), () -> model.isEditable(row, column), false);
    }

    /**
     * Returns texts from which the user chooses the content of an editable cell.
     *
     * @param row    row
     * @param column column
     * @return texts to choose from; empty if the user types the text
     */
    public List<String> getChoices(int row, int column) {
        return Callbacks.get(getWindow(), () -> model.getChoices(row, column), List.of());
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
        try {
            model.setText(row, column, text);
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
