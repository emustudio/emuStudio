/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.schema.ConnectionLine;
import net.emustudio.application.settings.PluginConnection;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;

/**
 * Edits connections of a plugin.
 */
final class ConnectionsTable extends JTable {
    private static final int BOTH = 2;
    private static final int FROM_ID = 3;
    private static final int TO_ID = 4;
    private static final int ACTIONS = 5;
    private static final String DELETE = "Delete this connection";

    /**
     * @param lines    connections to show
     * @param onChange called when a connection is changed
     * @param onDelete called when the user wants to delete a connection
     */
    ConnectionsTable(List<ConnectionLine> lines, Runnable onChange, Consumer<ConnectionLine> onDelete) {
        super(new Model(lines, onChange));
        getAccessibleContext().setAccessibleName("Connections");
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setSurrendersFocusOnKeystroke(true);
        setShowGrid(true);
        getTableHeader().setReorderingAllowed(false);
        getColumnModel().getColumn(FROM_ID).setCellEditor(new IdEditor());
        getColumnModel().getColumn(TO_ID).setCellEditor(new IdEditor());

        DeleteCell delete = new DeleteCell(onDelete);
        getColumnModel().getColumn(ACTIONS).setCellRenderer(delete);
        getColumnModel().getColumn(ACTIONS).setCellEditor(delete);
        setRowHeight(Math.max(getRowHeight(), delete.renderer.getPreferredSize().height));
        fitToHeader(BOTH);
        fitToHeader(ACTIONS);
    }

    /**
     * @return false if the edited cell is invalid
     */
    boolean stopEditing() {
        return !isEditing() || getCellEditor().stopCellEditing();
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int row = rowAtPoint(event.getPoint());
        int column = columnAtPoint(event.getPoint());
        if (row < 0 || column < 0) {
            return null;
        }
        switch (column) {
            case BOTH:
                return "Each plugin can use contexts of the other one";
            case ACTIONS:
                return DELETE;
            default:
                return String.valueOf(getValueAt(row, column));
        }
    }

    private void fitToHeader(int index) {
        TableColumn column = getColumnModel().getColumn(index);
        Component header = getTableHeader().getDefaultRenderer().getTableCellRendererComponent(
                this, column.getHeaderValue(), false, false, -1, index
        );
        int width = Math.max(32, header.getPreferredSize().width + 8);
        column.setMinWidth(width);
        column.setMaxWidth(width);
    }

    private static final class Model extends AbstractTableModel {
        private static final List<String> HEADERS = List.of("From", "To", "Both?", "From port", "To port", "Actions");

        private final List<ConnectionLine> lines;
        private final Runnable onChange;

        private Model(List<ConnectionLine> lines, Runnable onChange) {
            this.lines = List.copyOf(lines);
            this.onChange = onChange;
        }

        @Override
        public int getRowCount() {
            return lines.size();
        }

        @Override
        public int getColumnCount() {
            return HEADERS.size();
        }

        @Override
        public String getColumnName(int column) {
            return HEADERS.get(column);
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == BOTH ? Boolean.class : Object.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column >= BOTH;
        }

        @Override
        public Object getValueAt(int row, int column) {
            ConnectionLine line = lines.get(row);
            switch (column) {
                case 0:
                    return line.getFrom().getTitle();
                case 1:
                    return line.getTo().getTitle();
                case BOTH:
                    return line.isBidirectional();
                case FROM_ID:
                    return line.getFromPort();
                case TO_ID:
                    return line.getToPort();
                default:
                    return line;
            }
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            ConnectionLine line = lines.get(row);
            if (column == ACTIONS || value.equals(getValueAt(row, column))) {
                return;
            }
            if (column == BOTH) {
                line.setBidirectional((Boolean) value);
            } else if (column == FROM_ID) {
                line.setPorts((String) value, line.getToPort());
            } else {
                line.setPorts(line.getFromPort(), (String) value);
            }
            onChange.run();
        }
    }

    private static final class IdEditor extends DefaultCellEditor {
        private final JTextField field;

        private IdEditor() {
            super(new JTextField());
            this.field = (JTextField) getComponent();
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
            showError(false);
            return super.getTableCellEditorComponent(table, value, selected, row, column);
        }

        @Override
        public boolean stopCellEditing() {
            boolean valid = PluginConnection.isValidId(field.getText());
            showError(!valid);
            return valid && super.stopCellEditing();
        }

        private void showError(boolean invalid) {
            field.putClientProperty("JComponent.outline", invalid ? "error" : null);
            field.setToolTipText(invalid ? ConnectionDialog.ID_RULE : null);
        }
    }

    private static final class DeleteCell extends AbstractCellEditor implements TableCellRenderer, TableCellEditor {
        private final JButton renderer = createButton();
        private final JButton editor = createButton();
        private ConnectionLine line;

        private DeleteCell(Consumer<ConnectionLine> onDelete) {
            editor.addActionListener(e -> {
                fireEditingCanceled();
                onDelete.accept(line);
            });
        }

        private static JButton createButton() {
            JButton button = DialogParts.iconButton("delete", DELETE);
            button.putClientProperty("JButton.buttonType", "toolBarButton");
            button.setMargin(new Insets(0, 0, 0, 0));
            return button;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean hasFocus,
                                                       int row, int column) {
            return renderer;
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
            line = (ConnectionLine) value;
            return editor;
        }

        @Override
        public Object getCellEditorValue() {
            return line;
        }
    }
}
