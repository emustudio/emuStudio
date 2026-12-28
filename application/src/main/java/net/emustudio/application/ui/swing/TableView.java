/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.Palette;
import net.emustudio.application.annotations.AnnotationColors;
import net.emustudio.application.ui.TableWidget;
import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Table of a plugin model. The model is read again when the plugin calls {@link TableWidget#update()}.
 */
final class TableView extends SwingView<TableWidget> {
    private static final Border PADDING = BorderFactory.createEmptyBorder(0, 4, 0, 4);
    private static final String OPEN = "emustudio.open";
    private static final int VISIBLE_ROWS = 12;
    private static final int FLEXIBLE_WIDTH = 160;

    // Read by the adapter while the table is created, so they are initialized first
    private int rows;
    private String[] names = new String[0];
    private int[] lengths = new int[0];

    private final Adapter adapter = new Adapter();
    private final JTable table = new JTable(adapter) {
        @Override
        public String getToolTipText(MouseEvent e) {
            int row = rowAtPoint(e.getPoint());
            int column = columnAtPoint(e.getPoint());
            String tooltip = (row < 0 || column < 0) ? "" : widget.getTooltip(row, column);
            return tooltip.isEmpty() ? scroll.getToolTipText() : Parts.text(tooltip);
        }
    };
    private final JTableHeader header = table.getTableHeader();
    private final JScrollPane scroll = new JScrollPane(table);
    private boolean sized;
    private long updates = -1;
    private long selections = -1;

    TableView(TableWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setCellSelectionEnabled(true);
        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        header.setReorderingAllowed(false);
        header.setDefaultRenderer(new HeaderRenderer(header.getDefaultRenderer()));
        table.setDefaultRenderer(Object.class, new StyledRenderer());
        table.setSurrendersFocusOnKeystroke(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        table.getSelectionModel().addListSelectionListener(e -> selected(e.getValueIsAdjusting()));
        table.getColumnModel().getSelectionModel().addListSelectionListener(e -> selected(e.getValueIsAdjusting()));
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                int column = table.columnAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && row >= 0 && column >= 0
                        && !table.isCellEditable(row, column)) {
                    widget.userOpened(row, column);
                }
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), OPEN);
        table.getActionMap().put(OPEN, new AbstractAction() {
            @Override
            public boolean isEnabled() {
                int row = table.getSelectedRow();
                // otherwise Enter presses the main button of the window
                return widget.hasOpenAction() || (row >= 0 && table.isCellEditable(row, selectedColumn()));
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                int row = table.getSelectedRow();
                int column = selectedColumn();
                if (row < 0 || column < 0) {
                    return;
                }
                if (table.isCellEditable(row, column)) {
                    table.editCellAt(row, column);
                    Component editor = table.getEditorComponent();
                    if (editor != null) {
                        editor.requestFocusInWindow();
                    }
                } else {
                    widget.userOpened(row, column);
                }
            }
        });
    }

    @Override
    JComponent component() {
        return scroll;
    }

    @Override
    JComponent styled() {
        return table;
    }

    @Override
    JComponent focused() {
        return table;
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
        if (table.getColumnSelectionAllowed() == widget.isWholeRows()) {
            table.setColumnSelectionAllowed(!widget.isWholeRows());
        }
        long newUpdates = widget.getUpdates();
        if (newUpdates != updates) {
            updates = newUpdates;
            reload();
        }
        long newSelections = widget.getSelections();
        if (newSelections != selections) {
            selections = newSelections;
            select(widget.getSelectedRow(), widget.getSelectedColumn(), true);
        }
    }

    private void reload() {
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        int columns = widget.getColumnCount();
        String[] newNames = new String[columns];
        int[] newLengths = new int[columns];
        for (int i = 0; i < columns; i++) {
            newNames[i] = widget.getColumnName(i);
            newLengths[i] = widget.getColumnLength(i);
        }
        int newRows = widget.getRowCount();
        if (!sized || !Arrays.equals(names, newNames) || !Arrays.equals(lengths, newLengths)) {
            sized = true;
            names = newNames;
            lengths = newLengths;
            rows = newRows;
            adapter.fireTableStructureChanged();
            sizeColumns();
        } else if (rows != newRows) {
            rows = newRows;
            adapter.fireTableDataChanged();
        } else {
            table.repaint();
            return;
        }
        select(widget.getSelectedRow(), widget.getSelectedColumn(), false);
    }

    private void sizeColumns() {
        FontMetrics metrics = table.getFontMetrics(table.getFont());
        int charWidth = metrics.charWidth('0');
        int width = 0;
        boolean headers = false;
        for (int i = 0; i < names.length; i++) {
            TableColumn column = table.getColumnModel().getColumn(i);
            headers |= !names[i].isEmpty();
            if (lengths[i] > 0) {
                int headerWidth = header.getDefaultRenderer()
                        .getTableCellRendererComponent(table, names[i], false, false, -1, i)
                        .getPreferredSize().width;
                int columnWidth = Math.max(lengths[i] * charWidth + 12, headerWidth);
                column.setMinWidth(columnWidth);
                column.setMaxWidth(columnWidth);
                column.setPreferredWidth(columnWidth);
                width += columnWidth;
            } else {
                column.setPreferredWidth(FLEXIBLE_WIDTH);
                width += FLEXIBLE_WIDTH;
            }
        }
        table.setTableHeader(headers ? header : null);
        scroll.setColumnHeaderView(headers ? header : null);
        table.setPreferredScrollableViewportSize(new Dimension(
                Math.max(width, 120), table.getRowHeight() * VISIBLE_ROWS
        ));
        scroll.revalidate();
    }

    private void select(int row, int column, boolean scrollTo) {
        if (row < 0 || column < 0 || row >= table.getRowCount() || column >= table.getColumnCount()) {
            table.clearSelection();
            return;
        }
        table.changeSelection(row, column, false, false);
        if (scrollTo) {
            table.scrollRectToVisible(table.getCellRect(row, column, true));
        }
    }

    private void selected(boolean adjusting) {
        if (!isUpdating() && !adjusting) {
            widget.userSelected(table.getSelectedRow(), selectedColumn());
        }
    }

    private int selectedColumn() {
        int column = table.getSelectedColumn();
        return (column < 0 && widget.isWholeRows()) ? 0 : column;
    }

    private final class Adapter extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return rows;
        }

        @Override
        public int getColumnCount() {
            return names.length;
        }

        @Override
        public String getColumnName(int column) {
            return names[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            return widget.getText(row, column);
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return isShownEnabled() && widget.isEditable(row, column);
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            try {
                widget.userEdited(row, column, String.valueOf(value));
                table.repaint(table.getCellRect(row, column, true));
            } catch (IllegalArgumentException e) {
                String message = (e.getMessage() == null) ? "The text is not valid." : e.getMessage();
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                        table, message, "Invalid value", JOptionPane.ERROR_MESSAGE
                ));
            }
        }
    }

    /**
     * Aligns titles of columns as their cells.
     */
    private final class HeaderRenderer implements TableCellRenderer {
        private final TableCellRenderer original;

        private HeaderRenderer(TableCellRenderer original) {
            this.original = original;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            Component title = original.getTableCellRendererComponent(table, value, selected, focused, row, column);
            if (title instanceof JLabel) {
                ((JLabel) title).setHorizontalAlignment(alignment(column));
            }
            return title;
        }
    }

    private int alignment(int column) {
        return widget.isNumeric(column) ? SwingConstants.TRAILING : SwingConstants.LEADING;
    }

    private List<Color> marks(int row, int column) {
        return widget.getMarks(row, column).stream().map(Color::new).collect(Collectors.toList());
    }

    private final class StyledRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            setBorder(PADDING);
            Set<Style> style = widget.getStyle(row, column);
            boolean highlight = style.contains(Style.HIGHLIGHT);
            if (highlight) {
                EnumSet<Style> text = EnumSet.copyOf(style);
                text.remove(Style.HIGHLIGHT);
                style = text;
            }
            setHorizontalAlignment(alignment(column));
            setFont(SwingStyles.font(table.getFont(), style));
            if (!selected) {
                setForeground(SwingStyles.foreground(table.getForeground(), style));
                setBackground(highlight ? Palette.current().highlightBackground
                        : AnnotationColors.tint(table.getBackground(), marks(row, column)));
            }
            return this;
        }
    }
}
