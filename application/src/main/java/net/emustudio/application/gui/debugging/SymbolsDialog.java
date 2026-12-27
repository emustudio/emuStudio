/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.debugging;

import net.emustudio.application.Constants;
import net.emustudio.application.debugging.DebuggingImpl;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.List;

/**
 * Lists symbols which expressions can use: built-in ones and those of plugins.
 */
class SymbolsDialog extends JDialog {
    private static final String[] COLUMNS = {"Symbol", "Type", "Description"};
    private static final String SYNTAX = "<html><body style='width: 520px'>"
            + "Numbers: <code>42</code>, <code>0x2A</code>, <code>2Ah</code>, <code>0b101010</code>, "
            + "<code>'*'</code>. Texts: <code>\"abc\"</code>.<br>"
            + "Operators as in C: <code>* / % + - &lt;&lt; &gt;&gt; &lt; &lt;= &gt; &gt;= == != &amp; ^ | "
            + "&amp;&amp; || ?: ~ !</code>. Numbers are unsigned with 64 bits; <code>+</code> joins texts.<br>"
            + "Names ignore case. <code>a</code> is an address, <code>addr</code> if it is missing.</body></html>";

    SymbolsDialog(Window parent, DebuggingImpl debugging) {
        super(parent, "Expression symbols", ModalityType.MODELESS);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        List<DebuggingImpl.SymbolHelp> symbols = debugging.getSymbols();
        JTable table = new JTable(new AbstractTableModel() {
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
            public Object getValueAt(int row, int column) {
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
        });
        table.setFillsViewportHeight(true);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(110);
        table.getColumnModel().getColumn(1).setPreferredWidth(90);
        table.getColumnModel().getColumn(2).setPreferredWidth(360);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(580, 300));

        JLabel syntax = new JLabel(SYNTAX);
        syntax.setForeground(Constants.HINT_COLOR);

        JButton btnClose = new JButton("Close");
        btnClose.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        buttons.add(btnClose);

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(syntax, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(btnClose);
        getRootPane().registerKeyboardAction(
                e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        pack();
        setLocationRelativeTo(parent);
    }
}
