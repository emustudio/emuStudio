/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TerminalTextUtils;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.ThemeDefinition;
import com.googlecode.lanterna.gui2.AbstractInteractableComponent;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.InteractableRenderer;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.emulib.ui.Style;

import java.util.Set;

/**
 * Rows of cells which are read from a model when they are drawn, so large tables cost only the visible cells.
 * One cell is selected; arrows, Page Up/Down, Home and End move it, Enter opens it and Space changes a check box.
 */
final class Grid extends AbstractInteractableComponent<Grid> {
    static final int VISIBLE_ROWS = 12;
    private static final int FLEXIBLE_WIDTH = 20;

    /**
     * Cells of the grid. Called on the UI thread.
     */
    interface Model {
        int getRowCount();

        int getColumnCount();

        /**
         * @return header of the column; null if the grid has no header
         */
        String getColumnName(int column);

        /**
         * @return width in characters; 0 if the column takes the free space
         */
        int getColumnLength(int column);

        String getText(int row, int column);

        Set<Style> getStyle(int row, int column);

        /**
         * @return true if texts of the column are aligned to the right
         */
        default boolean isNumeric(int column) {
            return false;
        }
    }

    interface CellCondition {
        boolean test(int row, int column);
    }

    interface CellListener {
        void cell(int row, int column);
    }

    private final Model model;
    private CellListener onSelect;
    private CellListener onOpen;
    private CellCondition canOpen = (row, column) -> false;
    private CellListener onToggle;
    private CellCondition canToggle = (row, column) -> false;
    private boolean wholeRows;
    private boolean rowHeader;
    private int rows;
    private int columns;
    private String[] names = new String[0];
    private int[] lengths = new int[0];
    private int selectedRow = -1;
    private int selectedColumn = -1;
    private int topRow;
    private int firstColumn;
    private int visibleRows = VISIBLE_ROWS;

    Grid(Model model) {
        this.model = model;
    }

    void onSelect(CellListener listener) {
        this.onSelect = listener;
    }

    /**
     * Sets what Enter does.
     *
     * @param listener called with the selected cell
     * @param canOpen  tells whether Enter does something in a cell; otherwise the window gets the key
     */
    void onOpen(CellListener listener, CellCondition canOpen) {
        this.onOpen = listener;
        this.canOpen = canOpen;
    }

    /**
     * Sets what Space does.
     *
     * @param listener  called with the selected cell
     * @param canToggle tells whether Space does something in a cell; otherwise the window gets the key
     */
    void onToggle(CellListener listener, CellCondition canToggle) {
        this.onToggle = listener;
        this.canToggle = canToggle;
    }

    /**
     * Shows the selection in all cells of the row.
     *
     * @param wholeRows true for whole rows; false for one cell
     */
    void setWholeRows(boolean wholeRows) {
        if (this.wholeRows != wholeRows) {
            this.wholeRows = wholeRows;
            invalidate();
        }
    }

    /**
     * Makes the first column a header of rows, which cannot be selected. Highlighted values have the color of their
     * other styles.
     *
     * @param rowHeader true if the first column has titles of rows
     */
    void setRowHeader(boolean rowHeader) {
        this.rowHeader = rowHeader;
    }

    /**
     * Reads the size and the columns of the model again, and draws the cells again.
     */
    void reload() {
        rows = model.getRowCount();
        columns = model.getColumnCount();
        names = new String[columns];
        lengths = new int[columns];
        for (int i = 0; i < columns; i++) {
            names[i] = model.getColumnName(i);
            lengths[i] = model.getColumnLength(i);
        }
        if (selectedRow >= rows || selectedColumn >= columns) {
            selectedRow = -1;
            selectedColumn = -1;
        }
        topRow = Math.max(0, Math.min(topRow, rows - 1));
        firstColumn = Math.max(0, Math.min(firstColumn, columns - 1));
        invalidate();
    }

    int getSelectedRow() {
        return selectedRow;
    }

    int getSelectedColumn() {
        return selectedColumn;
    }

    /**
     * Selects a cell without telling the listener.
     *
     * @param row      row; -1 for none
     * @param column   column; -1 for none
     * @param scrollTo true to move the cell into view
     */
    void select(int row, int column, boolean scrollTo) {
        if (row < 0 || column < 0 || row >= rows || column >= columns) {
            selectedRow = -1;
            selectedColumn = -1;
        } else {
            selectedRow = row;
            selectedColumn = column;
            if (scrollTo) {
                scrollToSelection();
            }
        }
        invalidate();
    }

    boolean usesKey(KeyStroke key) {
        if (key.isCtrlDown() || key.isAltDown()) {
            return false;
        }
        switch (key.getKeyType()) {
            case ArrowUp:
            case ArrowDown:
            case ArrowLeft:
            case ArrowRight:
            case PageUp:
            case PageDown:
            case Home:
            case End:
                return true;
            case Enter:
                return onOpen != null && selectedRow >= 0 && canOpen.test(selectedRow, selectedColumn);
            case Character:
                return key.getCharacter() == ' ' && onToggle != null && selectedRow >= 0
                        && canToggle.test(selectedRow, selectedColumn);
            default:
                return false;
        }
    }

    /**
     * Tells whether a key would move the selection out of the grid, so the window can use it.
     */
    boolean leaves(KeyStroke key) {
        if (selectedRow < 0 || selectedColumn < 0 || key.isShiftDown()) {
            return false;
        }
        switch (key.getKeyType()) {
            case ArrowUp:
            case PageUp:
                return selectedRow == 0;
            case ArrowDown:
            case PageDown:
                return selectedRow == rows - 1;
            case ArrowLeft:
                return !wholeRows && selectedColumn == minColumn();
            case ArrowRight:
                return !wholeRows && selectedColumn == columns - 1;
            default:
                return false;
        }
    }

    private int minColumn() {
        return rowHeader ? 1 : 0;
    }

    @Override
    protected Result handleKeyStroke(KeyStroke key) {
        if (!usesKey(key) || rows == 0 || columns == 0) {
            return super.handleKeyStroke(key);
        }
        int row = Math.max(0, selectedRow);
        int column = Math.max(0, selectedColumn);
        switch (key.getKeyType()) {
            case ArrowUp:
                row--;
                break;
            case ArrowDown:
                row = (selectedRow < 0) ? 0 : row + 1;
                break;
            case ArrowLeft:
                column--;
                break;
            case ArrowRight:
                column = (selectedColumn < 0) ? minColumn() : column + 1;
                break;
            case PageUp:
                row -= Math.max(1, visibleRows - 1);
                break;
            case PageDown:
                row += Math.max(1, visibleRows - 1);
                break;
            case Home:
                row = 0;
                break;
            case End:
                row = rows - 1;
                break;
            case Enter:
                onOpen.cell(selectedRow, selectedColumn);
                return Result.HANDLED;
            case Character:
                onToggle.cell(selectedRow, selectedColumn);
                return Result.HANDLED;
            default:
                break;
        }
        moveTo(Math.max(0, Math.min(rows - 1, row)), Math.max(minColumn(), Math.min(columns - 1, column)));
        return Result.HANDLED;
    }

    @Override
    protected void afterEnterFocus(Interactable.FocusChangeDirection direction, Interactable previouslyInFocus) {
        // The selected cell is the keyboard cursor, so a focused grid needs one
        if (selectedRow < 0 && rows > 0 && columns > 0) {
            moveTo(topRow, Math.max(minColumn(), firstColumn));
        }
    }

    private void moveTo(int row, int column) {
        if (row != selectedRow || column != selectedColumn) {
            selectedRow = row;
            selectedColumn = column;
            scrollToSelection();
            invalidate();
            if (onSelect != null) {
                onSelect.cell(row, column);
            }
        }
    }

    private void scrollToSelection() {
        if (selectedRow < topRow) {
            topRow = selectedRow;
        } else if (selectedRow >= topRow + visibleRows) {
            topRow = selectedRow - visibleRows + 1;
        }
        if (selectedColumn < firstColumn) {
            firstColumn = selectedColumn;
        } else {
            int[] widths = widths(getSize().getColumns());
            while (firstColumn < selectedColumn && right(widths, firstColumn, selectedColumn) > getSize().getColumns()) {
                firstColumn++;
            }
        }
    }

    private boolean hasHeader() {
        for (String name : names) {
            if (name != null && !name.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private int fixedWidth(int column) {
        int header = (names[column] == null) ? 0 : TerminalTextUtils.getColumnWidth(names[column]);
        return Math.max(lengths[column], header);
    }

    /**
     * Shares the width among the columns. Flexible columns get the free space, but at least their header.
     */
    private int[] widths(int width) {
        int[] widths = new int[columns];
        int used = Math.max(0, columns - 1);
        int flexible = 0;
        for (int i = 0; i < columns; i++) {
            if (lengths[i] > 0) {
                widths[i] = fixedWidth(i);
                used += widths[i];
            } else {
                flexible++;
            }
        }
        if (flexible > 0) {
            int free = width - used;
            int left = flexible;
            for (int i = 0; i < columns; i++) {
                if (lengths[i] <= 0) {
                    int share = Math.max(fixedWidth(i), Math.max(1, free / left));
                    widths[i] = share;
                    free -= share;
                    left--;
                }
            }
        }
        return widths;
    }

    private static int right(int[] widths, int from, int to) {
        int x = 0;
        for (int i = from; i <= to; i++) {
            x += widths[i] + ((i > from) ? 1 : 0);
        }
        return x;
    }

    /**
     * Replaces control characters, which would move the cursor of the terminal.
     *
     * @param text text; can be null
     * @return text with spaces instead of control characters
     */
    static String printable(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder result = null;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isISOControl(text.charAt(i))) {
                if (result == null) {
                    result = new StringBuilder(text);
                }
                result.setCharAt(i, ' ');
            }
        }
        return (result == null) ? text : result.toString();
    }

    @Override
    protected InteractableRenderer<Grid> createDefaultRenderer() {
        return new Renderer();
    }

    private final class Renderer implements InteractableRenderer<Grid> {

        @Override
        public TerminalPosition getCursorLocation(Grid component) {
            return null;
        }

        @Override
        public TerminalSize getPreferredSize(Grid component) {
            int width = Math.max(0, columns - 1);
            for (int i = 0; i < columns; i++) {
                width += (lengths[i] > 0) ? fixedWidth(i) : Math.max(FLEXIBLE_WIDTH, fixedWidth(i));
            }
            int height = Math.max(1, Math.min(rows, VISIBLE_ROWS)) + (hasHeader() ? 1 : 0);
            return new TerminalSize(Math.max(10, width), height);
        }

        @Override
        public void drawComponent(TextGUIGraphics graphics, Grid grid) {
            ThemeDefinition theme = grid.getThemeDefinition();
            graphics.applyThemeStyle(theme.getNormal());
            graphics.fill(' ');
            int width = graphics.getSize().getColumns();
            int y = 0;
            int[] widths = widths(width);
            if (hasHeader()) {
                graphics.enableModifiers(SGR.BOLD, SGR.UNDERLINE);
                int x = 0;
                for (int c = firstColumn; c < columns && x < width; c++) {
                    String name = (names[c] == null) ? "" : names[c];
                    graphics.putString(x, 0, TerminalTextUtils.fitString(name, Math.min(widths[c], width - x)));
                    x += widths[c] + 1;
                }
                graphics.disableModifiers(SGR.BOLD, SGR.UNDERLINE);
                y = 1;
            }
            visibleRows = Math.max(1, graphics.getSize().getRows() - y);
            if (selectedRow >= 0 && (selectedRow < topRow || selectedRow >= topRow + visibleRows)) {
                scrollToSelection();
            }
            for (int r = topRow; r < rows && y < graphics.getSize().getRows(); r++, y++) {
                int x = 0;
                for (int c = firstColumn; c < columns && x < width; c++) {
                    int cellWidth = Math.min(widths[c], width - x);
                    drawCell(graphics, grid, theme, r, c, x, y, cellWidth);
                    x += widths[c] + 1;
                }
            }
        }

        private void drawCell(TextGUIGraphics graphics, Grid grid, ThemeDefinition theme, int row, int column,
                              int x, int y, int width) {
            Set<Style> style = model.getStyle(row, column);
            boolean selected = row == selectedRow && (wholeRows || column == selectedColumn);
            if (selected && grid.isFocused()) {
                graphics.applyThemeStyle(theme.getSelected());
            } else {
                graphics.applyThemeStyle(theme.getNormal());
                TextColor foreground = TerminalStyles.foreground(style);
                if (style.contains(Style.HIGHLIGHT)) {
                    graphics.setBackgroundColor(rowHeader ? TerminalStyles.valueBackground(style)
                            : TerminalStyles.HIGHLIGHT_BACKGROUND);
                    graphics.setForegroundColor(TextColor.ANSI.BLACK);
                } else if (foreground != null) {
                    graphics.setForegroundColor(foreground);
                }
                if (selected) {
                    graphics.enableModifiers(SGR.REVERSE);
                }
            }
            for (SGR sgr : TerminalStyles.effects(style)) {
                graphics.enableModifiers(sgr);
            }
            String text = model.getText(row, column);
            String fitted = TerminalTextUtils.fitString(printable(text), width);
            int free = width - TerminalTextUtils.getColumnWidth(fitted);
            String spaces = " ".repeat(Math.max(0, free));
            graphics.putString(x, y, model.isNumeric(column) ? spaces + fitted : fitted + spaces);
            graphics.applyThemeStyle(theme.getNormal());
        }
    }
}
