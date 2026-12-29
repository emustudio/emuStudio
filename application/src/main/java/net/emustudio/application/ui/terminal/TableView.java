/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.WindowBasedTextGUI;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.TableWidget;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;

import java.util.List;
import java.util.Set;

/**
 * Table of a plugin model. The model is read again when the plugin calls {@link TableWidget#update()}.
 * Enter edits an editable cell in a dialog, which offers choices of the cell if it has some, or opens the cell.
 * Space changes a check box.
 */
class TableView extends TerminalView<TableWidget> {
    private static final int VISIBLE_CHOICES = 10;
    private static final int CHECK_BOX_LENGTH = 3;

    private final Grid grid;
    private List<Column> columns = List.of();
    private long updates = -1;
    private long selections = -1;

    TableView(TableWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.grid = new Grid(new Grid.Model() {
            @Override
            public int getRowCount() {
                return widget.getRowCount();
            }

            @Override
            public int getColumnCount() {
                return columns.size();
            }

            @Override
            public String getColumnName(int column) {
                return columns.get(column).getName();
            }

            @Override
            public int getColumnLength(int column) {
                int length = columns.get(column).getLength();
                return isToggle(column) ? Math.max(length, CHECK_BOX_LENGTH) : length;
            }

            @Override
            public String getText(int row, int column) {
                String text = widget.getCell(row, column).getText();
                if (isToggle(column)) {
                    return Boolean.parseBoolean(text) ? "[x]" : "[ ]";
                }
                return text;
            }

            @Override
            public Set<Style> getStyle(int row, int column) {
                return widget.getCell(row, column).getStyle();
            }

            @Override
            public boolean isNumeric(int column) {
                return columns.get(column).isNumeric();
            }
        });
        grid.onSelect(widget::userSelected);
        grid.onOpen((row, column) -> {
            if (isShownEnabled() && isEditedInDialog(row, column)) {
                scheduler.later(() -> edit(row, column));
            } else {
                widget.userOpened(row, column);
            }
        }, (row, column) -> widget.hasOpenAction() || isEditedInDialog(row, column));
        grid.onToggle((row, column) -> {
            int toggle = widget.findToggle(row, column);
            scheduler.later(() -> change(row, toggle, widget.getToggledText(row, toggle)));
        }, (row, column) -> isShownEnabled() && widget.findToggle(row, column) >= 0);
    }

    @Override
    Component component() {
        return grid;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        return grid.usesKey(key) && !grid.leaves(key);
    }

    @Override
    String hint() {
        int row = grid.getSelectedRow();
        String cellHint = (row < 0) ? "" : widget.getCell(row, grid.getSelectedColumn()).getTooltip();
        return cellHint.isEmpty() ? super.hint() : cellHint;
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
        grid.setWholeRows(widget.isWholeRows());
        long newUpdates = widget.getUpdates();
        if (newUpdates != updates) {
            updates = newUpdates;
            columns = widget.getColumns();
            grid.setRowHeader(widget.hasRowHeader());
            grid.reload();
            grid.select(widget.getSelectedRow(), widget.getSelectedColumn(), false);
        }
        long newSelections = widget.getSelections();
        if (newSelections != selections) {
            selections = newSelections;
            grid.select(widget.getSelectedRow(), widget.getSelectedColumn(), true);
        }
    }

    private boolean isEditedInDialog(int row, int column) {
        return !isToggle(column) && widget.getCell(row, column).isEditable();
    }

    private boolean isToggle(int column) {
        return column >= 0 && column < columns.size() && columns.get(column).isToggle();
    }

    private void edit(int row, int column) {
        WindowBasedTextGUI gui = (WindowBasedTextGUI) grid.getTextGUI();
        if (gui == null || isDisposed()) {
            return;
        }
        String name = columns.get(column).getName();
        String title = name.isEmpty() ? "Edit" : "Edit " + name;
        Cell cell = widget.getCell(row, column);
        String oldText = cell.getText();
        List<String> choices = cell.getChoices();
        String text = choices.isEmpty()
                ? new InputDialog(title, "", oldText, 30, null).showDialog(gui)
                : new ChoiceDialog<>(title, "", choices, Math.max(0, choices.indexOf(oldText)), VISIBLE_CHOICES).showDialog(gui);
        if (text != null) {
            change(row, column, text);
        }
    }

    private void change(int row, int column, String text) {
        WindowBasedTextGUI gui = (WindowBasedTextGUI) grid.getTextGUI();
        if (gui == null || isDisposed()) {
            return;
        }
        try {
            widget.userEdited(row, column, text);
            grid.invalidate();
        } catch (IllegalArgumentException e) {
            String message = (e.getMessage() == null) ? "The text is not valid." : e.getMessage();
            InputDialog.showMessage(gui, "Invalid value", message);
        }
    }
}
