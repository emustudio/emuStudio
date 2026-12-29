/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.flow;

import net.jcip.annotations.Immutable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntUnaryOperator;

/**
 * Places jumps next to rows with instructions. Jumps to the same instruction are one arrow, so a busy target does not need
 * many lanes. Arrows with common rows have different lanes, and shorter arrows are closer to instructions. A jump from or to
 * an instruction without a row has a short arrow, which only points to it.
 */
@Immutable
public final class JumpLayout {
    public static final JumpLayout EMPTY = new JumpLayout(List.of());

    private final List<Arrow> arrows;

    private JumpLayout(List<Arrow> arrows) {
        this.arrows = List.copyOf(arrows);
    }

    /**
     * @param jumps jumps
     * @param rowOf returns the row with the instruction at an address, or -1. A row can have more instructions.
     * @param rows  number of rows
     * @param lanes number of lanes. Arrows which do not fit share the last one.
     * @return the layout
     */
    public static JumpLayout create(Collection<Jump> jumps, IntUnaryOperator rowOf, int rows, int lanes) {
        Map<List<Integer>, Arrow> grouped = new TreeMap<>(Comparator
                .<List<Integer>>comparingInt(key -> key.get(0))
                .thenComparingInt(key -> key.get(1)));
        for (Jump jump : jumps) {
            int sourceRow = rowOf.applyAsInt(jump.getSource());
            int targetRow = rowOf.applyAsInt(jump.getTarget());
            boolean up = jump.getTarget() <= jump.getSource();
            List<Integer> key;
            Direction outside;
            if (sourceRow >= 0 && targetRow >= 0) {
                key = List.of(targetRow, 0);
                outside = null;
            } else if (sourceRow >= 0) {
                key = List.of(sourceRow, up ? 1 : 2);
                outside = up ? Direction.UP : Direction.DOWN;
            } else if (targetRow >= 0) {
                key = List.of(targetRow, up ? 3 : 4);
                outside = up ? Direction.DOWN : Direction.UP;
            } else {
                continue;
            }
            grouped.computeIfAbsent(key, k -> new Arrow(targetRow, outside))
                    .add(jump, sourceRow);
        }

        List<Arrow> arrows = new ArrayList<>(grouped.values());
        arrows.sort(Comparator.comparingInt(arrow -> arrow.getBottomRow() - arrow.getTopRow()));
        assignLanes(arrows, rows, lanes);
        return new JumpLayout(arrows);
    }

    private static void assignLanes(List<Arrow> arrows, int rows, int lanes) {
        boolean[][] taken = new boolean[lanes][rows];
        for (Arrow arrow : arrows) {
            int lane = 0;
            while (lane < lanes - 1 && isTaken(taken[lane], arrow)) {
                lane++;
            }
            arrow.lane = lane;
            for (int row = arrow.getTopRow(); row <= arrow.getBottomRow(); row++) {
                taken[lane][row] = true;
            }
        }
    }

    private static boolean isTaken(boolean[] lane, Arrow arrow) {
        for (int row = arrow.getTopRow(); row <= arrow.getBottomRow(); row++) {
            if (lane[row]) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return arrows, the shortest first
     */
    public List<Arrow> getArrows() {
        return arrows;
    }

    public enum Direction {
        UP, DOWN
    }

    /**
     * Jumps to one instruction, or jumps between one instruction and instructions without rows in one direction.
     */
    public static final class Arrow {
        private final SortedSet<Integer> sources = new TreeSet<>();
        private final SortedSet<Integer> targets = new TreeSet<>();
        private final SortedSet<Integer> sourceRows = new TreeSet<>();
        private final int targetRow;
        private final Direction outside;
        private int lane;

        private Arrow(int targetRow, Direction outside) {
            this.targetRow = targetRow;
            this.outside = outside;
        }

        private void add(Jump jump, int sourceRow) {
            sources.add(jump.getSource());
            targets.add(jump.getTarget());
            if (sourceRow >= 0) {
                sourceRows.add(sourceRow);
            }
        }

        /**
         * @return addresses of instructions which jumped
         */
        public List<Integer> getSources() {
            return List.copyOf(sources);
        }

        /**
         * @return addresses where they jumped
         */
        public List<Integer> getTargets() {
            return List.copyOf(targets);
        }

        /**
         * @return rows of instructions which jumped; empty if they do not have rows
         */
        public List<Integer> getSourceRows() {
            return List.copyOf(sourceRows);
        }

        /**
         * @return row where they jumped, or -1 if it does not have a row
         */
        public int getTargetRow() {
            return targetRow;
        }

        /**
         * @return where the other end without rows is, or null if both ends have rows
         */
        public Direction getOutside() {
            return outside;
        }

        /**
         * @return addresses of the end without rows; empty if both ends have rows
         */
        public List<Integer> getOutsideAddresses() {
            if (outside == null) {
                return List.of();
            }
            return targetRow < 0 ? getTargets() : getSources();
        }

        /**
         * @return lane, 0 is the closest one to instructions
         */
        public int getLane() {
            return lane;
        }

        public int getTopRow() {
            return rowsWithTarget().first();
        }

        public int getBottomRow() {
            return rowsWithTarget().last();
        }

        /**
         * @return true if the arrow starts or ends in the row
         */
        public boolean touches(int row) {
            return row >= 0 && (row == targetRow || sourceRows.contains(row));
        }

        private SortedSet<Integer> rowsWithTarget() {
            if (targetRow < 0) {
                return sourceRows;
            }
            SortedSet<Integer> rows = new TreeSet<>(sourceRows);
            rows.add(targetRow);
            return rows;
        }
    }
}
