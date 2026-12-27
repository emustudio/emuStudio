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
import net.emustudio.application.debugging.CompiledExpression;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Expressions entered by the user, with their values. Values are not updated while the CPU runs. A value which differs
 * from its value at the previous stop of the emulation is bold.
 */
public class WatchesPanel extends JPanel {
    private static final int EXPRESSION = 0;
    private static final int VALUE = 1;

    private final DebuggingImpl debugging;
    private final List<Watch> watches = new ArrayList<>();
    private final WatchesModel model = new WatchesModel();
    private final JTable table = new JTable(model);
    private final JTextField txtExpression = new JTextField();
    private final JButton btnRemove = new JButton("Remove");
    private boolean running;

    public WatchesPanel(DebuggingImpl debugging) {
        super(new BorderLayout(0, 4));
        this.debugging = Objects.requireNonNull(debugging);

        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.putClientProperty("terminateEditOnFocusLost", true);
        table.setDefaultRenderer(Object.class, new WatchRenderer());
        table.getSelectionModel().addListSelectionListener(e -> btnRemove.setEnabled(table.getSelectedRowCount() > 0));
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "removeWatches");
        table.getActionMap().put("removeWatches", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                removeSelected();
            }
        });
        JTextField editor = new JTextField();
        editor.setFont(Constants.FONT_MONOSPACED);
        table.getColumnModel().getColumn(EXPRESSION).setCellEditor(new DefaultCellEditor(editor));
        table.setRowHeight(Math.max(table.getRowHeight(), editor.getPreferredSize().height));

        txtExpression.setFont(Constants.FONT_MONOSPACED);
        txtExpression.setToolTipText("Expression, for example: hex(pc) or a + 1. Press Enter to add it.");
        txtExpression.addActionListener(e -> add());
        JButton btnAdd = new JButton("Add");
        btnAdd.addActionListener(e -> add());
        JPanel addRow = new JPanel(new BorderLayout(4, 0));
        addRow.add(txtExpression, BorderLayout.CENTER);
        addRow.add(btnAdd, BorderLayout.EAST);

        btnRemove.setEnabled(false);
        btnRemove.addActionListener(e -> removeSelected());
        JButton btnSymbols = new JButton("Symbols...");
        btnSymbols.setToolTipText("Show symbols and operators which expressions can use");
        btnSymbols.addActionListener(e -> new SymbolsDialog(SwingUtilities.getWindowAncestor(this), debugging)
                .setVisible(true));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        buttons.add(btnRemove);
        buttons.add(btnSymbols);

        JLabel hint = new JLabel("Double-click an expression to change it.");
        hint.setForeground(Constants.HINT_COLOR);
        JPanel south = new JPanel(new BorderLayout(0, 2));
        south.add(buttons, BorderLayout.NORTH);
        south.add(hint, BorderLayout.SOUTH);

        setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        add(addRow, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
    }

    /**
     * Updates values. Called in the event dispatch thread; it does nothing while the CPU runs.
     */
    public void refresh() {
        if (running) {
            return;
        }
        watches.forEach(Watch::evaluate);
        if (!watches.isEmpty()) {
            model.fireTableRowsUpdated(0, watches.size() - 1);
        }
    }

    /**
     * While the CPU runs, values are shown as they were before.
     */
    public void emulationStarted() {
        running = true;
        table.repaint();
    }

    /**
     * Called each time the emulation stops, also after a step or a reset. Values are compared with the values at the
     * previous stop. Refreshes between two stops (for example when memory changes) keep that comparison, so it does not
     * matter which of the events of one step comes first.
     */
    public void emulationStopped() {
        running = false;
        watches.forEach(Watch::stop);
        if (!watches.isEmpty()) {
            model.fireTableRowsUpdated(0, watches.size() - 1);
        }
    }

    private void add() {
        String source = txtExpression.getText().strip();
        if (source.isEmpty()) {
            txtExpression.requestFocusInWindow();
            return;
        }
        Watch watch = new Watch(debugging.compileOrInvalid(source));
        if (!running) {
            watch.stop();
        }
        watches.add(watch);
        int row = watches.size() - 1;
        model.fireTableRowsInserted(row, row);
        table.scrollRectToVisible(table.getCellRect(row, 0, true));
        txtExpression.setText("");
    }

    private void removeSelected() {
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        int[] rows = table.getSelectedRows();
        for (int i = rows.length - 1; i >= 0; i--) {
            watches.remove(rows[i]);
        }
        if (rows.length > 0) {
            model.fireTableDataChanged();
        }
    }

    private final class Watch {
        final CompiledExpression expression;
        Evaluation value = Evaluation.BLANK;
        Evaluation atLastStop;
        Evaluation atPreviousStop;

        Watch(CompiledExpression expression) {
            this.expression = expression;
        }

        void evaluate() {
            value = expression.evaluateCurrent();
        }

        void stop() {
            evaluate();
            atPreviousStop = atLastStop;
            atLastStop = value;
        }

        boolean isChanged() {
            return atPreviousStop != null && !value.getText().equals(atPreviousStop.getText());
        }
    }

    private final class WatchesModel extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return watches.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return (column == EXPRESSION) ? "Expression" : "Value";
        }

        @Override
        public Object getValueAt(int row, int column) {
            Watch watch = watches.get(row);
            return (column == EXPRESSION) ? watch.expression.getSource() : watch.value;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == EXPRESSION;
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            String source = String.valueOf(value).strip();
            if (source.isEmpty()) {
                watches.remove(row);
                fireTableRowsDeleted(row, row);
            } else if (!source.equals(watches.get(row).expression.getSource())) {
                Watch watch = new Watch(debugging.compileOrInvalid(source));
                if (!running) {
                    watch.stop();
                }
                watches.set(row, watch);
                fireTableRowsUpdated(row, row);
            }
        }
    }

    private final class WatchRenderer extends DefaultTableCellRenderer {
        private final Font plain = Constants.FONT_MONOSPACED;
        private final Font bold = plain.deriveFont(Font.BOLD);
        private final Font italic = plain.deriveFont(Font.ITALIC);

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            // DefaultTableCellRenderer keeps a color set by setForeground, so reset it for every cell
            setForeground(null);
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setFont(plain);
            Watch watch = watches.get(row);
            if (column == VALUE) {
                if (watch.value.isError()) {
                    setFont(italic);
                    if (!isSelected) {
                        setForeground(Constants.ERROR_COLOR);
                    }
                } else if (watch.isChanged() && !running) {
                    setFont(bold);
                }
                if (running && !isSelected) {
                    setForeground(Constants.HINT_COLOR);
                }
            }
            setToolTipText(watch.expression.getSource() + " = " + watch.value.getText());
            return this;
        }
    }
}
