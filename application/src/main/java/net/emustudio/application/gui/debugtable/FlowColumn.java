/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.Palette;
import net.emustudio.application.debugging.flow.ExecutedJumps;
import net.emustudio.application.debugging.flow.Jump;
import net.emustudio.application.debugging.flow.JumpLayout;
import net.emustudio.application.debugging.flow.JumpLayout.Arrow;
import net.emustudio.application.debugging.flow.JumpLayout.Direction;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Arrows beside instructions of the debugger table, which show where the CPU jumped. A click on an arrow which leads out
 * of the page shows its other end; the CPU stays where it is.
 */
final class FlowColumn extends MouseAdapter {
    private static final int LANES = 6;
    private static final int LANE_WIDTH = 5;
    private static final int MARGIN = 3;
    private static final int HEAD = 5;
    private static final int END_OFFSET = 3; // arrows leave below the middle of a row and come above it
    private static final int CLICK_WIDTH = 7;
    private static final int MAX_ADDRESSES = 16;

    private final DebugTable table;
    private final DebugTableModel model;
    private final ExecutedJumps jumps;

    private List<ArrowShape> shapes = List.of(); // as they were painted
    private Arrow hovered;
    private int hoveredRow = -1;
    private int followed = -1;

    FlowColumn(DebugTable table, DebugTableModel model, ExecutedJumps jumps) {
        this.table = Objects.requireNonNull(table);
        this.model = Objects.requireNonNull(model);
        this.jumps = Objects.requireNonNull(jumps);
    }

    static int getMinWidth() {
        return UIScale.scale(2 * MARGIN + 2 * HEAD + LANES * LANE_WIDTH);
    }

    void paint(Graphics graphics) {
        Rectangle column = getBounds();
        if (!graphics.hitClip(column.x, column.y, column.width, column.height)) {
            return;
        }
        int rows = model.getRowCount();
        IntUnaryOperator rowOf = model.createRowFinder();
        List<Jump> visible = jumps.getJumps(address -> rowOf.applyAsInt(address) >= 0);
        shapes = JumpLayout.create(visible, rowOf, rows, LANES).getArrows().stream()
                .map(arrow -> new ArrowShape(arrow, column))
                .collect(Collectors.toList());

        Predicate<Arrow> emphasized = findEmphasized(rows, rowOf);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.clip(column);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setColor(Palette.current().hint);
            g.setStroke(new BasicStroke(UIScale.scale(1f)));
            shapes.stream().filter(shape -> !emphasized.test(shape.arrow)).forEach(shape -> shape.paint(g));
            g.setColor(Palette.current().highlight);
            g.setStroke(new BasicStroke(UIScale.scale(2f)));
            shapes.stream().filter(shape -> emphasized.test(shape.arrow)).forEach(shape -> shape.paint(g));
        } finally {
            g.dispose();
        }
    }

    private Predicate<Arrow> findEmphasized(int rows, IntUnaryOperator rowOf) {
        if (hovered != null && shapes.stream().anyMatch(shape -> isSame(shape.arrow, hovered))) {
            return arrow -> isSame(arrow, hovered);
        }
        if (shapes.stream().anyMatch(shape -> shape.arrow.touches(hoveredRow))) {
            return arrow -> arrow.touches(hoveredRow);
        }
        int row = IntStream.range(0, rows)
                .filter(model::isRowAtCurrentInstruction)
                .findFirst()
                .orElseGet(() -> followed < 0 ? -1 : rowOf.applyAsInt(followed));
        return arrow -> arrow.touches(row);
    }

    // Arrows are created again by every painting
    private static boolean isSame(Arrow first, Arrow second) {
        return second != null && first.getOutside() == second.getOutside()
                && first.getSources().equals(second.getSources()) && first.getTargets().equals(second.getTargets());
    }

    String getToolTipText(Point point) {
        Arrow arrow = findArrow(point);
        if (arrow != null) {
            String text = "Jump from " + format(arrow.getSources()) + " to " + format(arrow.getTargets());
            return arrow.getOutside() == null ? text : text + ". Click to show it.";
        }
        int row = table.rowAtPoint(point);
        return shapes.stream().anyMatch(shape -> shape.arrow.touches(row))
                ? null : "Jumps appear here when the CPU executes them";
    }

    private String format(List<Integer> addresses) {
        String text = addresses.stream().limit(MAX_ADDRESSES).map(model::formatAddress)
                .collect(Collectors.joining(", "));
        return addresses.size() > MAX_ADDRESSES ? text + " and " + (addresses.size() - MAX_ADDRESSES) + " more" : text;
    }

    @Override
    public void mouseMoved(MouseEvent e) {
        boolean inside = getBounds().contains(e.getPoint());
        hover(inside ? findArrow(e.getPoint()) : null, inside ? table.rowAtPoint(e.getPoint()) : -1);
    }

    @Override
    public void mouseExited(MouseEvent e) {
        hover(null, -1);
    }

    @Override
    public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e) || !table.isEnabled()) {
            return;
        }
        Arrow arrow = findArrow(e.getPoint());
        List<Integer> addresses = arrow == null ? List.of() : arrow.getOutsideAddresses();
        if (addresses.size() == 1) {
            follow(addresses.get(0));
        } else if (addresses.size() > 1) {
            createMenu(addresses).show(table, e.getX(), e.getY());
        }
    }

    private JPopupMenu createMenu(List<Integer> addresses) {
        JPopupMenu menu = new JPopupMenu();
        addresses.stream().limit(MAX_ADDRESSES).forEach(address ->
                menu.add(new JMenuItem("Show " + model.formatAddress(address))).addActionListener(e -> follow(address)));
        if (addresses.size() > MAX_ADDRESSES) {
            menu.add(new JMenuItem("and " + (addresses.size() - MAX_ADDRESSES) + " more")).setEnabled(false);
        }
        return menu;
    }

    private void follow(int address) {
        followed = address;
        hover(null, -1);
        model.showLocation(address);
    }

    private void hover(Arrow arrow, int row) {
        if (row == hoveredRow && (arrow == null ? hovered == null : isSame(arrow, hovered))) {
            return;
        }
        hovered = arrow;
        hoveredRow = row;
        table.setCursor(arrow != null && arrow.getOutside() != null
                ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
        table.repaint(getBounds());
    }

    /**
     * @return the arrow at the point; one which can be clicked has a priority. Null if there is none.
     */
    private Arrow findArrow(Point point) {
        Arrow found = null;
        for (ArrowShape shape : shapes) {
            if (shape.contains(point) && (found == null || found.getOutside() == null)) {
                found = shape.arrow;
            }
        }
        return found;
    }

    private Rectangle getBounds() {
        int column = table.convertColumnIndexToView(model.getFlowColumn());
        Rectangle bounds = table.getCellRect(0, column, true);
        bounds.height = table.getRowCount() * table.getRowHeight();
        return bounds;
    }

    private final class ArrowShape {
        private final Arrow arrow;
        private final Path2D line = new Path2D.Float();
        private final Path2D head = new Path2D.Float();
        private final float start;
        private final float lane;
        private final float corner = UIScale.scale(2f);

        ArrowShape(Arrow arrow, Rectangle column) {
            this.arrow = arrow;
            this.start = column.x + UIScale.scale((float) MARGIN);
            this.lane = start + UIScale.scale(HEAD + LANE_WIDTH * (arrow.getLane() + 0.5f));

            float offset = UIScale.scale((float) END_OFFSET);
            boolean incoming = arrow.getTargetRow() >= 0;
            if (arrow.getOutside() == null) {
                float target = middleOf(arrow.getTargetRow()) - offset;
                for (int row : arrow.getSourceRows()) {
                    float source = middleOf(row) + offset;
                    turn(start, source, target);
                    lineToInstruction(target, target < source ? 1 : -1);
                }
                addHeadToInstruction(target);
            } else {
                boolean up = arrow.getOutside() == Direction.UP;
                int row = incoming ? arrow.getTargetRow() : arrow.getSourceRows().get(0);
                float edge = (up ? row : row + 1) * table.getRowHeight() + (up ? 1 : -1);
                if (incoming) {
                    float target = middleOf(row) - offset;
                    line.moveTo(lane, edge);
                    lineToInstruction(target, up ? -1 : 1);
                    addHeadToInstruction(target);
                } else {
                    float direction = up ? 1 : -1;
                    float size = UIScale.scale((float) HEAD) * 0.7f;
                    turn(start, middleOf(row) + offset, edge);
                    line.lineTo(lane, edge + direction * size);
                    addHead(lane, edge, lane - size, edge + direction * size, lane + size, edge + direction * size);
                }
            }
        }

        private float middleOf(int row) {
            return (row + 0.5f) * table.getRowHeight();
        }

        private void turn(float from, float y, float towards) {
            float direction = towards < y ? -1 : 1;
            line.moveTo(from, y);
            line.lineTo(lane - corner, y);
            line.quadTo(lane, y, lane, y + direction * corner);
        }

        /**
         * @param side 1 if the line comes from below, -1 if from above
         */
        private void lineToInstruction(float y, float side) {
            line.lineTo(lane, y + side * corner);
            line.quadTo(lane, y, lane - corner, y);
            line.lineTo(start + UIScale.scale((float) HEAD), y);
        }

        private void addHeadToInstruction(float y) {
            float size = UIScale.scale((float) HEAD);
            addHead(start, y, start + size, y - size * 0.6f, start + size, y + size * 0.6f);
        }

        private void addHead(float x1, float y1, float x2, float y2, float x3, float y3) {
            head.moveTo(x1, y1);
            head.lineTo(x2, y2);
            head.lineTo(x3, y3);
            head.closePath();
        }

        void paint(Graphics2D g) {
            g.draw(line);
            g.fill(head);
        }

        boolean contains(Point point) {
            return head.contains(point)
                    || new BasicStroke(UIScale.scale((float) CLICK_WIDTH)).createStrokedShape(line).contains(point);
        }
    }
}
