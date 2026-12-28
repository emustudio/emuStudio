/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import net.emustudio.application.debugging.DebuggingImpl;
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
    private static final String[] COLUMNS = {"Symbol", "Type", "Description"};
    private static final int[] LENGTHS = {20, 10, 60};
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
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public int getColumnLength(int column) {
            return LENGTHS[column];
        }

        @Override
        public String getText(int row, int column) {
            DebuggingImpl.SymbolHelp symbol = symbols.get(row);
            switch (column) {
                case 0:
                    return symbol.getUsage();
                case 1:
                    return symbol.getType();
                default:
                    return symbol.getDescription();
            }
        }
    }
}
