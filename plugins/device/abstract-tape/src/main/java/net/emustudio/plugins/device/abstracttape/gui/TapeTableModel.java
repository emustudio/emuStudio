/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.abstracttape.AbstractTapeContextImpl;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;

import java.util.Objects;
import java.util.Set;

/**
 * Cells of the tape as rows: the head, the position and the symbol. An editable tape has one more empty row at the
 * end, so the user can write a new symbol there.
 */
public class TapeTableModel implements TableModel {
    public static final int COLUMN_HEAD = 0;
    public static final int COLUMN_POSITION = 1;
    public static final int COLUMN_SYMBOL = 2;

    static final String HEAD = "▶";

    private static final Set<Style> POSITION_STYLE = Set.of(Style.MONOSPACE, Style.MUTED);
    private static final Set<Style> HEAD_STYLE = Set.of(Style.HIGHLIGHT, Style.BOLD);
    private static final Set<Style> HEAD_POSITION_STYLE = Set.of(Style.HIGHLIGHT, Style.MONOSPACE);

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
    public int getColumnCount() {
        return COLUMN_SYMBOL + 1;
    }

    @Override
    public String getColumnName(int column) {
        switch (column) {
            case COLUMN_HEAD:
                return "Head";
            case COLUMN_POSITION:
                return "Cell";
            default:
                return "Symbol";
        }
    }

    @Override
    public int getColumnLength(int column) {
        switch (column) {
            case COLUMN_HEAD:
                return 4;
            case COLUMN_POSITION:
                return 6;
            default:
                return 0;
        }
    }

    @Override
    public boolean isNumeric(int column) {
        return column == COLUMN_POSITION;
    }

    @Override
    public String getText(int row, int column) {
        switch (column) {
            case COLUMN_HEAD:
                return row == tape.getHeadPosition() ? HEAD : "";
            case COLUMN_POSITION:
                return String.valueOf(row);
            default:
                return tape.getSymbolAt(row).map(TapeSymbol::toText).orElse("");
        }
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        boolean head = tape.isHighlightHeadPosition() && row == tape.getHeadPosition();
        switch (column) {
            case COLUMN_POSITION:
                return head ? HEAD_POSITION_STYLE : POSITION_STYLE;
            default:
                return head ? HEAD_STYLE : Set.of();
        }
    }

    @Override
    public boolean isEditable(int row, int column) {
        return column == COLUMN_SYMBOL && tape.isEditable();
    }

    /**
     * Writes a symbol to the cell. Empty text empties the cell.
     *
     * @throws IllegalArgumentException if the tape does not accept the symbol
     */
    @Override
    public void setText(int row, int column, String text) {
        if (!isEditable(row, column)) {
            throw new IllegalArgumentException("The cell cannot be edited");
        }
        tape.setSymbolAt(row, TapeSymbol.guess(text));
    }
}
