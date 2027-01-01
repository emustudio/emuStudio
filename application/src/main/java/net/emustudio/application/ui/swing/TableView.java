/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.Palette;
import net.emustudio.application.annotations.AnnotationColors;
import net.emustudio.application.ui.TableWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Table of a plugin model. The model is read again when the plugin calls {@link TableWidget#update()}.
 * <p>
 * In a grid of values (see {@link TableWidget#hasRowHeader()}), titles of rows are beside the scrolled table. Columns
 * share the whole width, and values are in their centers.
 */
final class TableView extends SwingView<TableWidget> {
    private static final Border PADDING = BorderFactory.createEmptyBorder(0, 4, 0, 4);
    private static final String OPEN = "emustudio.open";
    private static final String TOGGLE = "emustudio.toggle";
    private static final int VISIBLE_ROWS = 12;
    private static final int FLEXIBLE_WIDTH = 160;
    private static final int MIN_WIDTH = 15;
    private static final int PADDING_WIDTH = 12;
    private static final int VISIBLE_GRID_ROWS = 19;
    private static final int GRID_PADDING_WIDTH = 28;
    private static final int ROW_HEADER_PADDING_WIDTH = 40;

    // Read by the adapter while the table is created, so they are initialized first
    private int rows;
    private List<Column> columns = List.of();
    private boolean grid;
    private int[] usualWidths = {}; // by index in the view; 0 if the column shares free space

    private final Adapter adapter = new Adapter();
    private final JTable table = new JTable(adapter) {
        @Override
        public void addNotify() {
            super.addNotify();
            sizeColumnsForScreen();
        }

        @Override
        public void doLayout() {
            TableColumn resized = header.getResizingColumn();
            if (resized == null) {
                layoutColumns(super::doLayout);
            } else {
                layoutResizedColumn(resized, super::doLayout);
            }
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int row = rowAtPoint(e.getPoint());
            int column = columnAtPoint(e.getPoint());
            String tooltip = (row < 0 || column < 0) ? "" : widget.getCell(row, modelColumn(column)).getTooltip();
            if (!tooltip.isEmpty()) {
                return Parts.text(tooltip);
            }
            String cut = (row < 0 || column < 0) ? null : textIfShortened(row, column);
            return (cut != null) ? cut : scroll.getToolTipText();
        }

        @Override
        public TableCellEditor getCellEditor(int row, int column) {
            List<String> choices = widget.getCell(row, modelColumn(column)).getChoices();
            return choices.isEmpty() ? super.getCellEditor(row, column) : choiceEditor(choices);
        }

        @Override
        public Component prepareEditor(TableCellEditor editor, int row, int column) {
            Component component = super.prepareEditor(editor, row, column);
            if (grid && component instanceof JTextComponent) {
                ((JTextComponent) component).selectAll(); // a typed value replaces the old one
            }
            return component;
        }
    };
    private final JTableHeader header = table.getTableHeader();
    private final JTable rowHeader = new JTable(new RowTitles());
    private final JScrollPane scroll = new JScrollPane(table);
    private Font sizedFont;
    private AffineTransform sizedScale;
    private long updates = -1;
    private long selections = -1;

    TableView(TableWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        table.setCellSelectionEnabled(true);
        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        header.setReorderingAllowed(false);
        header.setDefaultRenderer(new HeaderRenderer(header.getDefaultRenderer()));
        table.setDefaultRenderer(Object.class, new StyledRenderer());
        table.setSurrendersFocusOnKeystroke(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.addPropertyChangeListener("graphicsConfiguration", e -> {
            if (table.isDisplayable()) {
                SwingUtilities.invokeLater(this::sizeColumnsForScreen); // the window is on another screen
            }
        });

        table.getSelectionModel().addListSelectionListener(e -> selected(e.getValueIsAdjusting()));
        table.getColumnModel().getSelectionModel().addListSelectionListener(e -> selected(e.getValueIsAdjusting()));
        table.addMouseListener(new MouseAdapter() {
            private int pressedRow = -1;
            private int pressedColumn = -1;

            @Override
            public void mousePressed(MouseEvent e) {
                boolean left = SwingUtilities.isLeftMouseButton(e);
                pressedRow = left ? table.rowAtPoint(e.getPoint()) : -1;
                pressedColumn = left ? table.columnAtPoint(e.getPoint()) : -1;
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                int column = modelColumn(table.columnAtPoint(e.getPoint()));
                if (row >= 0 && row == pressedRow && column >= 0 && column == modelColumn(pressedColumn)
                        && SwingUtilities.isLeftMouseButton(e) && isToggleEnabled(row, column)) {
                    toggle(row, column);
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                int column = table.columnAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && row >= 0 && column >= 0
                        && !table.isCellEditable(row, column) && !isToggle(modelColumn(column))) {
                    widget.userOpened(row, modelColumn(column));
                }
            }
        });
        rowHeader.setDefaultRenderer(Object.class, new RowTitleRenderer());
        rowHeader.setFocusable(false);
        rowHeader.setRowSelectionAllowed(false);
        rowHeader.setShowGrid(false);
        rowHeader.setIntercellSpacing(new Dimension(0, 0));
        scroll.addMouseWheelListener(this::wheelMoved);
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), OPEN);
        table.getActionMap().put(OPEN, new AbstractAction() {
            @Override
            public boolean isEnabled() {
                int row = table.getSelectedRow();
                // otherwise Enter presses the main button of the window
                return widget.hasOpenAction() || (row >= 0 && isEditable(row, selectedColumn()));
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                int row = table.getSelectedRow();
                int column = selectedColumn();
                if (row < 0 || column < 0) {
                    return;
                }
                if (isEditable(row, column)) {
                    table.editCellAt(row, viewColumn(column));
                    Component editor = table.getEditorComponent();
                    if (editor != null) {
                        editor.requestFocusInWindow();
                        if (editor instanceof JComboBox && editor.isShowing()) {
                            ((JComboBox<?>) editor).showPopup();
                        }
                    }
                } else {
                    widget.userOpened(row, column);
                }
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), TOGGLE);
        table.getActionMap().put(TOGGLE, new AbstractAction() {
            @Override
            public boolean isEnabled() {
                // otherwise Space starts editing of the cell
                return !table.isEditing() && isShownEnabled()
                        && widget.findToggle(table.getSelectedRow(), selectedColumn()) >= 0;
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                int row = table.getSelectedRow();
                toggle(row, widget.findToggle(row, selectedColumn()));
            }
        });
    }

    private void toggle(int row, int modelColumn) {
        adapter.setValueAt(widget.getToggledText(row, modelColumn), row, modelColumn);
        table.repaint();
    }

    private boolean isToggle(int modelColumn) {
        return modelColumn >= 0 && columns.get(modelColumn).isToggle();
    }

    private boolean isToggleEnabled(int row, int modelColumn) {
        return isShownEnabled() && isToggle(modelColumn) && widget.getCell(row, modelColumn).isEditable();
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
        // If nothing depends on the selected row, the user can select more of them and copy them
        int mode = (widget.isWholeRows() && !widget.hasSelectAction())
                ? ListSelectionModel.MULTIPLE_INTERVAL_SELECTION : ListSelectionModel.SINGLE_SELECTION;
        if (table.getSelectionModel().getSelectionMode() != mode) {
            table.setSelectionMode(mode); // clears the selection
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
        List<Column> newColumns = widget.getColumns();
        int newRows = widget.getRowCount();
        boolean newGrid = widget.hasRowHeader();
        if (sizedFont == null || grid != newGrid || !columns.equals(newColumns)) {
            grid = newGrid;
            columns = newColumns;
            rows = newRows;
            adapter.fireTableStructureChanged();
            if (grid) {
                table.removeColumn(table.getColumnModel().getColumn(0));
            }
            sizeColumns();
        } else if (rows != newRows) {
            rows = newRows;
            adapter.fireTableDataChanged();
        } else {
            table.repaint();
            rowHeader.repaint();
            return;
        }
        rowHeader.revalidate();
        rowHeader.repaint();
        select(widget.getSelectedRow(), widget.getSelectedColumn(), false);
    }

    /**
     * Sizes the columns again if the scale of the screen changed. Widths of texts depend on it, and it is not known until
     * the table is in a window.
     */
    private void sizeColumnsForScreen() {
        if (sizedFont != null && !Objects.equals(sizedScale, getScale())) {
            sizeColumns();
        }
    }

    private AffineTransform getScale() {
        GraphicsConfiguration screen = table.getGraphicsConfiguration();
        return (screen == null) ? null : screen.getDefaultTransform();
    }

    private int getHeaderWidth(int view, String name) {
        CellRendererPane pane = new CellRendererPane();
        header.add(pane); // the renderer must be in the window to measure the text for the screen
        Component cell = header.getDefaultRenderer().getTableCellRendererComponent(table, name, false, false, -1, view);
        pane.add(cell);
        int width = cell.getPreferredSize().width;
        header.remove(pane);
        return width;
    }

    /**
     * Gives free space only to columns without a length. Others have their usual width or the one set by the user. If the
     * table gets narrower, columns widened by the user shrink too, but not below the usual width.
     */
    private void layoutColumns(Runnable layout) {
        TableColumnModel shown = table.getColumnModel();
        for (int view = 0; view < usualWidths.length; view++) {
            if (usualWidths[view] > 0) {
                TableColumn column = shown.getColumn(view);
                int width = column.getPreferredWidth();
                column.setMinWidth(Math.min(width, usualWidths[view]));
                column.setMaxWidth(width);
            }
        }
        layout.run();
        for (int view = 0; view < usualWidths.length; view++) {
            if (usualWidths[view] > 0) {
                TableColumn column = shown.getColumn(view);
                column.setMinWidth(MIN_WIDTH);
                column.setMaxWidth(Integer.MAX_VALUE);
            }
        }
    }

    /**
     * Lays out columns while the user resizes one of them. Other columns with a length keep their widths, so space is
     * taken from or given to columns without a length. Only widths changed by the user are saved as preferred.
     */
    private void layoutResizedColumn(TableColumn resized, Runnable layout) {
        List<TableColumn> shown = Collections.list(table.getColumnModel().getColumns());
        int[] preferred = shown.stream().mapToInt(TableColumn::getPreferredWidth).toArray();
        int resizedView = shown.indexOf(resized);
        boolean hasLength = usualWidths[resizedView] > 0;
        if (hasLength) {
            int free = table.getWidth();
            for (int view = 0; view < usualWidths.length; view++) {
                if (view != resizedView) {
                    free -= (usualWidths[view] > 0) ? shown.get(view).getWidth() : MIN_WIDTH;
                }
            }
            resized.setWidth(Math.min(resized.getWidth(), Math.max(free, usualWidths[resizedView])));
            header.setResizingColumn(null); // otherwise Swing takes space only from columns on the right
        }
        for (int view = 0; view < usualWidths.length; view++) {
            if (usualWidths[view] > 0) {
                TableColumn column = shown.get(view);
                int width = column.getWidth();
                column.setMinWidth(width);
                column.setMaxWidth(width);
            }
        }
        layout.run();
        header.setResizingColumn(resized);
        for (int view = 0; view < usualWidths.length; view++) {
            TableColumn column = shown.get(view);
            column.setMinWidth(MIN_WIDTH);
            column.setMaxWidth(Integer.MAX_VALUE);
            boolean changedByUser = hasLength ? (view == resizedView) : (usualWidths[view] == 0);
            column.setPreferredWidth(changedByUser ? column.getWidth() : preferred[view]);
        }
    }

    private void sizeColumns() {
        sizedFont = table.getFont();
        sizedScale = getScale();
        header.setFont(grid ? sizedFont : UIManager.getFont("TableHeader.font"));
        FontMetrics metrics = table.getFontMetrics(sizedFont);
        int charWidth = metrics.charWidth('0');
        int width = 0;
        boolean headers = false;
        usualWidths = new int[table.getColumnCount()];
        for (int view = 0; view < table.getColumnCount(); view++) {
            TableColumn column = table.getColumnModel().getColumn(view);
            Column shown = columns.get(column.getModelIndex());
            headers |= !shown.getName().isEmpty();
            if (grid) {
                int columnWidth = Math.max(1, shown.getLength()) * charWidth + GRID_PADDING_WIDTH;
                column.setPreferredWidth(columnWidth);
                width += columnWidth;
            } else if (shown.getLength() > 0) {
                int columnWidth = Math.max(
                        shown.getLength() * charWidth + PADDING_WIDTH, getHeaderWidth(view, shown.getName())
                );
                usualWidths[view] = columnWidth;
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
                Math.max(width, 120), table.getRowHeight() * (grid ? VISIBLE_GRID_ROWS : VISIBLE_ROWS)
        ));
        if (grid) {
            rowHeader.setFont(sizedFont);
            rowHeader.setRowHeight(table.getRowHeight());
            rowHeader.setPreferredScrollableViewportSize(new Dimension(
                    columns.get(0).getLength() * charWidth + ROW_HEADER_PADDING_WIDTH, 0
            ));
        }
        scroll.setRowHeaderView(grid ? rowHeader : null);
        scroll.revalidate();
    }

    @Override
    void applyStyle(Set<Style> style) {
        super.applyStyle(style);
        if (sizedFont != null && !sizedFont.equals(table.getFont())) {
            sizeColumns();
        }
    }

    /**
     * If there is nothing to scroll, the wheel works as keys Page Up and Page Down of the window.
     */
    private void wheelMoved(MouseWheelEvent e) {
        WindowWidget window = widget.getWindow();
        if (!window.hasKeyListener() || table.getHeight() > scroll.getViewport().getHeight()) {
            return;
        }
        Key key = Key.of((e.getWheelRotation() < 0) ? Key.Code.PAGE_UP : Key.Code.PAGE_DOWN);
        for (int i = Math.abs(e.getWheelRotation()); i > 0; i--) {
            window.userKey(new net.emustudio.emulib.ui.KeyEvent(key, net.emustudio.emulib.ui.KeyEvent.NO_CHARACTER, true));
            window.userKey(new net.emustudio.emulib.ui.KeyEvent(key, net.emustudio.emulib.ui.KeyEvent.NO_CHARACTER, false));
        }
    }

    /**
     * Tells whether a key would move the selection out of the table, so the table does not use it.
     *
     * @param table table with the focus
     * @param e     key
     * @return true if the window can use the key
     */
    static boolean leavesTable(JTable table, KeyEvent e) {
        int row = table.getSelectedRow();
        int column = table.getSelectedColumn();
        if (row < 0 || column < 0 || e.isShiftDown() || e.isControlDown() || e.isAltDown() || e.isMetaDown()) {
            return false;
        }
        switch (e.getKeyCode()) {
            case KeyEvent.VK_UP:
            case KeyEvent.VK_KP_UP:
            case KeyEvent.VK_PAGE_UP:
                return row == 0;
            case KeyEvent.VK_DOWN:
            case KeyEvent.VK_KP_DOWN:
            case KeyEvent.VK_PAGE_DOWN:
                return row == table.getRowCount() - 1;
            case KeyEvent.VK_LEFT:
            case KeyEvent.VK_KP_LEFT:
                return column == 0;
            case KeyEvent.VK_RIGHT:
            case KeyEvent.VK_KP_RIGHT:
                return column == table.getColumnCount() - 1;
            default:
                return false;
        }
    }

    private String textIfShortened(int row, int column) {
        Component cell = table.prepareRenderer(table.getCellRenderer(row, column), row, column);
        return (cell instanceof JLabel && cell.getPreferredSize().width > table.getCellRect(row, column, false).width)
                ? Parts.text(((JLabel) cell).getText()) : null;
    }

    private TableCellEditor choiceEditor(List<String> choices) {
        JComboBox<String> combo = new JComboBox<>(choices.toArray(new String[0]));
        combo.setSelectedIndex(-1); // stays so if the text of the cell is not one of the choices
        combo.setFont(table.getFont());
        return new DefaultCellEditor(combo);
    }

    private int modelColumn(int viewColumn) {
        return (viewColumn < 0) ? viewColumn : table.convertColumnIndexToModel(viewColumn);
    }

    private int viewColumn(int modelColumn) {
        return (modelColumn < 0) ? modelColumn : table.convertColumnIndexToView(modelColumn);
    }

    private boolean isEditable(int row, int modelColumn) {
        return modelColumn >= 0 && adapter.isCellEditable(row, modelColumn);
    }

    private void select(int row, int modelColumn, boolean scrollTo) {
        int column = viewColumn(modelColumn);
        if (row < 0 || column < 0 || row >= table.getRowCount()) {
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
        int column = modelColumn(table.getSelectedColumn());
        return (column < 0 && widget.isWholeRows()) ? 0 : column;
    }

    private final class Adapter extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return rows;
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
        public Object getValueAt(int row, int column) {
            return widget.getCell(row, column).getText();
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            // An editor would be closed by an update of the table before the user releases the mouse
            return isShownEnabled() && !isToggle(column) && widget.getCell(row, column).isEditable();
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (value == null) {
                return; // nothing was chosen
            }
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
     * The first column of a grid.
     */
    private final class RowTitles extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return rows;
        }

        @Override
        public int getColumnCount() {
            return 1;
        }

        @Override
        public Object getValueAt(int row, int column) {
            return widget.getCell(row, column).getText();
        }
    }

    private final class RowTitleRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            super.getTableCellRendererComponent(table, value, false, false, row, column);
            setHorizontalAlignment(CENTER);
            setForeground(header.getForeground());
            setBackground(header.getBackground());
            return this;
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

    private int alignment(int viewColumn) {
        Column column = columns.get(modelColumn(viewColumn));
        if (grid || column.isToggle()) {
            return SwingConstants.CENTER;
        }
        return column.isNumeric() ? SwingConstants.TRAILING : SwingConstants.LEADING;
    }

    private static List<Color> marks(Cell cell) {
        return cell.getMarks().stream().map(Color::new).collect(Collectors.toList());
    }

    private final class StyledRenderer extends DefaultTableCellRenderer {
        private final JCheckBox checkBox = new JCheckBox();
        private final Shortener shortener = new Shortener();

        @Override
        public String getText() {
            return (shortener == null) ? super.getText() : shortener.text(super.getText()); // null in the super constructor
        }

        @Override
        protected void paintComponent(Graphics g) {
            shortener.paint(this, () -> super.paintComponent(g));
        }

        @Override
        public void updateUI() {
            super.updateUI();
            if (checkBox != null) { // it is null when called from the constructor of the superclass
                checkBox.updateUI();
            }
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused,
                                                       int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            setBorder(PADDING);
            Cell cell = widget.getCell(row, modelColumn(column));
            Set<Style> style = cell.getStyle();
            Color background = table.getBackground();
            if (style.contains(Style.HIGHLIGHT) && grid) {
                background = Palette.current().highlightBackground(style);
                style = Set.of();
            } else if (style.contains(Style.HIGHLIGHT)) {
                background = Palette.current().highlightBackground;
                EnumSet<Style> text = EnumSet.copyOf(style);
                text.remove(Style.HIGHLIGHT);
                style = text;
            }
            setHorizontalAlignment(alignment(column));
            setFont(SwingStyles.font(table.getFont(), style));
            if (!selected) {
                setForeground(SwingStyles.foreground(table.getForeground(), style));
                setBackground(AnnotationColors.tint(background, marks(cell)));
            }
            if (columns.get(modelColumn(column)).isToggle()) {
                checkBox.setHorizontalAlignment(CENTER);
                checkBox.setOpaque(true);
                checkBox.setBackground(getBackground());
                checkBox.setSelected(Boolean.parseBoolean(cell.getText()));
                checkBox.setEnabled(isShownEnabled() && cell.isEditable());
                return checkBox;
            }
            return this;
        }
    }
}
