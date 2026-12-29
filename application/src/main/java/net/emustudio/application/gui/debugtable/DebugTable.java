/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.Palette;
import net.emustudio.application.annotations.AnnotationColors;
import net.emustudio.application.debugging.flow.ExecutedJumps;
import net.emustudio.application.gui.GuiUtils;

import javax.swing.*;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.util.Map;
import java.util.Objects;

/**
 * Instructions around the current one.
 * <p>
 * The table shows one page of the memory, so a row gets another address with every step. Therefore an address is selected,
 * not a row.
 */
public class DebugTable extends JTable {
    /**
     * Property which changes when another address is selected
     */
    public static final String SELECTED_LOCATION = "selectedLocation";

    private static final int BREAKPOINT_WIDTH = 24;
    private static final int DEFAULT_WIDTH = 90;
    private static final Map<String, Integer> WIDTHS = Map.of(
            "Label", 100, "Address", 80, "Instruction", 180, "Opcode", 110, "Flow", 80
    );

    private final DebugTableModel tableModel;
    private final FlowColumn flow; // null if there is no CPU
    private int selectedLocation = -1;

    /**
     * @param jumps jumps of the CPU, or null if there is no CPU
     */
    public DebugTable(DebugTableModel tableModel, ExecutedJumps jumps) {
        super(Objects.requireNonNull(tableModel));
        this.tableModel = tableModel;

        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setShowVerticalLines(false);
        setShowHorizontalLines(true);
        setIntercellSpacing(new Dimension(0, 1));
        setFillsViewportHeight(true);
        setAutoResizeMode(AUTO_RESIZE_OFF);
        int textHeight = getFontMetrics(GuiUtils.monospaced(Font.PLAIN, getFont().getSize())).getHeight();
        setRowHeight(Math.max(UIScale.scale(22), textHeight) + UIScale.scale(4));
        ((JLabel) getTableHeader().getDefaultRenderer()).setHorizontalAlignment(SwingConstants.CENTER);

        setDefaultRenderer(Object.class, new TextCellRenderer(this, tableModel));
        setDefaultRenderer(Boolean.class, new BooleanCellRenderer(this));
        for (int i = 0; i < tableModel.getColumnCount(); i++) {
            TableColumn column = getColumnModel().getColumn(i);
            if (tableModel.getColumnClass(i) == Boolean.class) {
                column.setCellEditor(new BooleanCellEditor());
                column.setMinWidth(UIScale.scale(BREAKPOINT_WIDTH));
                column.setMaxWidth(UIScale.scale(BREAKPOINT_WIDTH));
                column.setPreferredWidth(UIScale.scale(BREAKPOINT_WIDTH));
            } else {
                column.setPreferredWidth(
                        UIScale.scale(WIDTHS.getOrDefault(tableModel.getColumnName(i), DEFAULT_WIDTH))
                );
            }
        }

        new RepeatsControl(this, tableModel).install(); // before arrows, because both change the cursor
        this.flow = (jumps == null) ? null : new FlowColumn(this, tableModel, jumps);
        if (flow != null) {
            TableColumn column = getColumnModel().getColumn(tableModel.getFlowColumn());
            column.setMinWidth(FlowColumn.getMinWidth());
            column.setCellRenderer(new BooleanCellRenderer(this));
            addMouseListener(flow);
            addMouseMotionListener(flow);
        }
        orderColumns();

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                tableModel.setMaxRows(getVisibleRect().height / getRowHeight());
            }
        });
    }

    /**
     * Shows the label before the address which it names, and jumps between instructions and comments.
     */
    private void orderColumns() {
        int label = findColumn("Label");
        int address = findColumn("Address");
        if (label >= 0 && address >= 0 && label > address) {
            moveColumn(label, address);
        }
        int comment = tableModel.getCommentColumn();
        if (flow != null && comment >= 0) {
            moveColumn(convertColumnIndexToView(tableModel.getFlowColumn()), convertColumnIndexToView(comment));
        }
    }

    private int findColumn(String name) {
        for (int i = 0; i < getColumnCount(); i++) {
            if (name.equals(getColumnName(i))) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return getParent() != null && getPreferredSize().width < getParent().getWidth();
    }

    /**
     * Columns keep their widths, and the last one gets the rest of the table.
     */
    @Override
    public void doLayout() {
        int count = getColumnCount();
        int rest = getWidth();
        for (int i = 0; i < count; i++) {
            TableColumn column = getColumnModel().getColumn(i);
            int preferred = column.getPreferredWidth();
            column.setWidth(i == count - 1 ? Math.max(preferred, rest) : preferred);
            rest -= column.getWidth();
        }
    }

    /**
     * @return selected address, or -1. It can be outside of the page.
     */
    public int getSelectedLocation() {
        return selectedLocation;
    }

    public void selectLocation(int location) {
        int old = selectedLocation;
        selectedLocation = location;
        repaint();
        firePropertyChange(SELECTED_LOCATION, old, location);
    }

    /**
     * Selects an address, and turns the page if it does not show the address.
     */
    public void showLocation(int location) {
        boolean shown = false;
        for (int row = 0; row < getRowCount() && !shown; row++) {
            shown = tableModel.isShownAt(row, location);
        }
        if (!shown) {
            tableModel.showLocation(location);
        }
        selectLocation(location);
    }

    @Override
    public void changeSelection(int row, int column, boolean toggle, boolean extend) {
        super.changeSelection(row, column, toggle, extend);
        if (row >= 0 && row < getRowCount()) {
            selectLocation(tableModel.getLocationAt(row));
        }
    }

    @Override
    public boolean isCellSelected(int row, int column) {
        return tableModel.isShownAt(row, selectedLocation);
    }

    Color getRowBackground(int row) {
        if (tableModel.isRowAtCurrentInstruction(row)) {
            return Palette.current().currentInstruction;
        }
        // The selected row has also an outline, so it does not have to hide the colors
        Color background = isCellSelected(row, 0)
                ? UIManager.getColor("Table.selectionInactiveBackground") : getBackground();
        return AnnotationColors.tint(background, tableModel.getAnnotationColors(row));
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (flow != null) {
            flow.paint(g);
        }
        paintSelection(g);
    }

    private void paintSelection(Graphics graphics) {
        Graphics g = graphics.create();
        g.setColor(UIManager.getColor("Table.selectionBackground"));
        for (int row = 0; row < getRowCount(); row++) {
            if (isCellSelected(row, 0)) {
                g.drawRect(0, row * getRowHeight(), getWidth() - 1, getRowHeight() - 1);
            }
        }
        g.dispose();
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int row = rowAtPoint(event.getPoint());
        int column = columnAtPoint(event.getPoint());
        if (row < 0 || column < 0) {
            return null;
        }
        int modelColumn = convertColumnIndexToModel(column);
        if (flow != null && modelColumn == tableModel.getFlowColumn()) {
            return flow.getToolTipText(event.getPoint());
        }
        if (modelColumn == tableModel.getMarkerColumn() || tableModel.isInstructionText(modelColumn)) {
            String repeats = RepeatsControl.describe(tableModel, row);
            if (repeats != null) {
                return repeats;
            }
        }
        return tableModel.getToolTipAt(row, modelColumn);
    }
}
