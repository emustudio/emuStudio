/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.gui;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.abstracttape.AbstractTapeContextImpl;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;

import java.util.List;
import java.util.Objects;

/**
 * Cells of the tape as rows: the head, the position and the symbol. An editable tape has one more empty row at the
 * end, so the user can write a new symbol there.
 */
public class TapeTableModel implements TableModel {
    public static final int COLUMN_HEAD = 0;
    public static final int COLUMN_POSITION = 1;
    public static final int COLUMN_SYMBOL = 2;

    static final String HEAD = "▶";

    private static final List<Column> COLUMNS = List.of(
            Column.of("Head").length(4), Column.of("Cell").length(6).numeric(), Column.of("Symbol")
    );

    private final AbstractTapeContextImpl tape;

    public TapeTableModel(AbstractTapeContextImpl tape) {
        this.tape = Objects.requireNonNull(tape);
    }

    @Override
    public int getRowCount() {
        int rows = Math.max(tape.getSize(), tape.getHeadPosition() + 1);
        return tape.isEditable() ? rows + 1 : rows;
    }

    @Override
    public List<Column> getColumns() {
        return COLUMNS;
    }

    @Override
    public Cell getCell(int row, int column) {
        boolean head = row == tape.getHeadPosition();
        boolean highlighted = head && tape.isHighlightHeadPosition();
        if (column == COLUMN_POSITION) {
            return Cell.of(String.valueOf(row)).style(Style.MONOSPACE, highlighted ? Style.HIGHLIGHT : Style.MUTED);
        }
        Cell cell = Cell.of(
                (column == COLUMN_HEAD) ? (head ? HEAD : "") : tape.getSymbolAt(row).map(TapeSymbol::toText).orElse("")
        );
        if (highlighted) {
            cell = cell.style(Style.HIGHLIGHT, Style.BOLD);
        }
        return isEditable(column) ? cell.editable() : cell;
    }

    /**
     * Writes a symbol to the cell. Empty text empties the cell.
     *
     * @throws IllegalArgumentException if the tape does not accept the symbol
     */
    public void edit(int row, int column, String text) {
        if (!isEditable(column)) {
            throw new IllegalArgumentException("The cell cannot be edited");
        }
        tape.setSymbolAt(row, TapeSymbol.guess(text));
    }

    private boolean isEditable(int column) {
        return column == COLUMN_SYMBOL && tape.isEditable();
    }
}
