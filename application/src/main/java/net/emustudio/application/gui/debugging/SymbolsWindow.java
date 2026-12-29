/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Window;

import java.util.List;

/**
 * Lists symbols which expressions can use: built-in ones and those of plugins.
 */
public final class SymbolsWindow {
    private static final List<Column> COLUMNS = List.of(
            Column.of("Symbol").length(20), Column.of("Type").length(10), Column.of("Description").length(60)
    );
    private static final String SYNTAX = "Numbers: 42, 0x2A, 2Ah, 0b101010, '*'. Texts: \"abc\".\n"
            + "Operators as in C: * / % + - << >> < <= > >= == != & ^ | && || ?: ~ !\n"
            + "Numbers are unsigned with 64 bits; + joins texts.\n"
            + "Names ignore case. a is an address, addr if it is missing.";

    private final Window window;

    public SymbolsWindow(GUI gui, DebuggingImpl debugging) {
        this.window = gui.window("Expression symbols");
        window.label(SYNTAX).style(Style.MUTED);
        window.table(new SymbolsModel(debugging.getSymbols())).grow();
        Panel buttons = window.row();
        buttons.label("").grow();
        buttons.button("Close", window::close);
    }

    public void show() {
        window.show();
    }

    private static final class SymbolsModel implements TableModel {
        private final List<DebuggingImpl.SymbolHelp> symbols;

        SymbolsModel(List<DebuggingImpl.SymbolHelp> symbols) {
            this.symbols = symbols;
        }

        @Override
        public int getRowCount() {
            return symbols.size();
        }

        @Override
        public List<Column> getColumns() {
            return COLUMNS;
        }

        @Override
        public Cell getCell(int row, int column) {
            DebuggingImpl.SymbolHelp symbol = symbols.get(row);
            switch (column) {
                case 0:
                    return Cell.of(symbol.getUsage());
                case 1:
                    return Cell.of(symbol.getType());
                default:
                    return Cell.of(symbol.getDescription());
            }
        }
    }
}
