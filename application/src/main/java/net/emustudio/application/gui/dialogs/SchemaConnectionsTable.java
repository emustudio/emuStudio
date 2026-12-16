/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.schema.elements.ConnectionLine;
import net.emustudio.emulib.application.ContextPool;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;

final class SchemaConnectionsTable extends JTable {
    private static final int BOTH = 2;
    private static final int FROM_PORT = 3;
    private static final int TO_PORT = 4;
    private static final int ACTIONS = 5;
    private static final String DELETE_TOOLTIP = "Delete this connection";
    private static final Icon DELETE_ICON = EmuStudioGui.loadIcon(
            "/net/emustudio/application/gui/icons/remove.png", SchemaConnectionsTable.class);

    SchemaConnectionsTable(EmuStudioGui gui, List<ConnectionLine> lines, Runnable changed, Consumer<ConnectionLine> delete) {
        super(new ConnectionsModel(lines, changed));
        setName("schemaConnections");
        getAccessibleContext().setAccessibleName("Schema connections");
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setSurrendersFocusOnKeystroke(true);
        setShowGrid(true);
        getTableHeader().setReorderingAllowed(false);
        getColumnModel().getColumn(FROM_PORT).setCellEditor(portEditor(gui));
        getColumnModel().getColumn(TO_PORT).setCellEditor(portEditor(gui));

        var actionCell = new DeleteCell(delete);
        var actions = getColumnModel().getColumn(ACTIONS);
        actions.setCellRenderer(actionCell);
        actions.setCellEditor(actionCell);
        setRowHeight(Math.max(getRowHeight(), actionCell.renderer.getPreferredSize().height));
        sizeControlColumn(BOTH);
        sizeControlColumn(ACTIONS);
    }

    private static TableCellEditor portEditor(EmuStudioGui gui) {
        JTextField field = gui.textField("", 8);
        return new DefaultCellEditor(field) {
            @Override
            public boolean stopCellEditing() {
                try {
                    ContextPool.requirePortId(field.getText());
                } catch (IllegalArgumentException invalid) {
                    field.setToolTipText("Enter up to 32 lowercase letters, digits or hyphens, starting with a letter.");
                    Toolkit.getDefaultToolkit().beep();
                    return false;
                }
                field.setToolTipText(null);
                return super.stopCellEditing();
            }
        };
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
                return "Allow each plugin to look up contexts owned by the other";
            case ACTIONS:
                return DELETE_TOOLTIP;
            default:
                return (String) getValueAt(row, column);
        }
    }

    private void sizeControlColumn(int index) {
        var column = getColumnModel().getColumn(index);
        var header = getTableHeader().getDefaultRenderer().getTableCellRendererComponent(
                this, column.getHeaderValue(), false, false, -1, index);
        int width = Math.max(32, header.getPreferredSize().width + 8);
        column.setMinWidth(width);
        column.setMaxWidth(width);
    }

    private static final class ConnectionsModel extends AbstractTableModel {
        private static final List<String> HEADERS = List.of("From", "To", "Both?", "From port", "To port", "Actions");
        private final List<ConnectionLine> lines;
        private final Runnable changed;

        ConnectionsModel(List<ConnectionLine> lines, Runnable changed) {
            this.lines = lines;
            this.changed = changed;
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
            var line = lines.get(row);
            switch (column) {
                case 0:
                    return line.from().displayTitle();
                case 1:
                    return line.to().displayTitle();
                case BOTH:
                    return line.isBidirectional();
                case FROM_PORT:
                    return line.fromPort();
                case TO_PORT:
                    return line.toPort();
                default:
                    return line;
            }
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            var line = lines.get(row);
            switch (column) {
                case BOTH:
                    if (line.isBidirectional() == (Boolean) value) return;
                    line.setBidirectional((Boolean) value);
                    break;
                case FROM_PORT:
                    if (line.fromPort().equals(value)) return;
                    line.setPorts((String) value, line.toPort());
                    break;
                case TO_PORT:
                    if (line.toPort().equals(value)) return;
                    line.setPorts(line.fromPort(), (String) value);
                    break;
                default:
                    return;
            }
            changed.run();
        }
    }

    private static final class DeleteCell extends AbstractCellEditor implements TableCellRenderer, TableCellEditor {
        private final JButton renderer = deleteButton();
        private final JButton editor = deleteButton();
        private ConnectionLine line;

        DeleteCell(Consumer<ConnectionLine> delete) {
            editor.addActionListener(event -> {
                fireEditingCanceled();
                delete.accept(line);
            });
        }

        private static JButton deleteButton() {
            JButton button = new JButton(DELETE_ICON);
            button.setMargin(new Insets(0, 0, 0, 0));
            button.setToolTipText(DELETE_TOOLTIP);
            button.getAccessibleContext().setAccessibleName(DELETE_TOOLTIP);
            return button;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                       boolean focused, int row, int column) {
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
