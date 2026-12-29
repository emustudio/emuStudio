/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.listing;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.NotThreadSafe;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

/**
 * Pages in which adjacent identical instructions are folded to one row.
 * <p>
 * Only the first two instructions of a run are decoded. The run continues while each memory cell equals the cell one
 * instruction before it, so even a memory full of zeros costs just one comparison for each cell. The page is computed once,
 * until {@link #refresh()}.
 * <p>
 * A run ends before the current instruction, the instruction in the middle row, a label, and where a breakpoint or a comment
 * starts or ends, so a folded row never hides any of them.
 */
@NotThreadSafe
final class FoldingPager extends Pager {
    // Decoding from an arbitrary address can start inside an instruction. After a few instructions it does not matter.
    private static final int UNRELIABLE_ROWS = 8;
    private static final int CELLS_PER_ROW = 16;
    private static final int MAX_SHIFT = 5;

    private final Decoder decoder;
    private final IntFunction<?> memory;
    private final IntSupplier memorySize;
    private final IntSupplier currentLocation;
    private final AnnotationStore annotations;
    private final NavigableMap<Integer, Integer> expanded = new TreeMap<>(); // first address -> address after the last one

    private int rowCount = PaginatingDisassembler.INSTR_PER_PAGE;
    private int shown = -1; // address in the middle row, or -1 for the current instruction
    private int shownUntilMove = -1; // if not -1, the page is shown only while this is the current instruction
    private volatile Page page; // null if it must be computed

    /**
     * @param memory reads a memory cell without side effects
     */
    FoldingPager(Decoder decoder, IntFunction<?> memory, IntSupplier memorySize, IntSupplier currentLocation,
                 AnnotationStore annotations) {
        this.decoder = Objects.requireNonNull(decoder);
        this.memory = Objects.requireNonNull(memory);
        this.memorySize = Objects.requireNonNull(memorySize);
        this.currentLocation = Objects.requireNonNull(currentLocation);
        this.annotations = Objects.requireNonNull(annotations);
    }

    /**
     * Forgets the computed page, because the memory or annotations could change. Any thread can call it.
     */
    void refresh() {
        page = null;
    }

    void collapseAll() {
        expanded.clear();
        refresh();
    }

    @Override
    int getInstructionsPerPage() {
        return rowCount;
    }

    @Override
    void setInstructionsPerPage(int value) {
        rowCount = value;
        refresh();
    }

    @Override
    int rowToLocation(int currentLocation, int row) {
        Row shownRow = getPage(currentLocation).get(row);
        return shownRow == null ? -1 : shownRow.start;
    }

    @Override
    boolean isRowAtCurrentInstruction(int row) {
        int current = currentLocation.getAsInt();
        return rowToLocation(current, row) == current;
    }

    /**
     * @return number of instructions in the row
     */
    int getRepeats(int row) {
        Row shownRow = getPage().get(row);
        return shownRow == null ? 0 : shownRow.getRepeats();
    }

    /**
     * @return true if the row shows the first instruction of an expanded run
     */
    boolean isExpanded(int row) {
        Row shownRow = getPage().get(row);
        return shownRow != null && expanded.containsKey(shownRow.start);
    }

    /**
     * @return true if the row shows an instruction of an expanded run
     */
    boolean isInExpanded(int row) {
        Row shownRow = getPage().get(row);
        return shownRow != null && findExpanded(shownRow.start) != null;
    }

    /**
     * @return row with the instruction, or -1 if it is not on the page
     */
    int findRow(int location) {
        return getPage().find(location);
    }

    /**
     * Expands a folded row, or collapses the expanded run which the row belongs to. The first instruction of the run stays
     * in its row.
     */
    void toggle(int row) {
        Page before = getPage();
        Row clicked = before.get(row);
        if (clicked == null) {
            return;
        }
        Map.Entry<Integer, Integer> run = findExpanded(clicked.start);
        int start;
        if (run != null) {
            start = run.getKey();
            expanded.remove(start);
        } else if (clicked.getRepeats() > 1) {
            start = clicked.start;
            expanded.put(start, clicked.end);
        } else {
            return;
        }
        refresh();

        int middleRow = rowCount / 2;
        int startRow = Math.max(0, before.find(start));
        if (startRow <= middleRow) {
            int middle = getLast(after(start, middleRow - startRow + 1), start);
            if (middle != before.middle) {
                shownUntilMove = (shown < 0) ? before.current : shownUntilMove;
                shown = middle;
            }
        }
    }

    @Override
    void pagePrevious() {
        Row first = getPage().get(0);
        if (first == null || first.start == 0) {
            return;
        }
        List<Row> rows = before(first.start, rowCount - 1); // the first row will be the last one
        if (rows.size() < rowCount - 1) {
            pageFirst();
        } else {
            show(rowCount / 2 < rows.size() ? rows.get(rowCount / 2).start : first.start);
        }
    }

    @Override
    void pageNext() {
        Row last = getPage().get(rowCount - 1);
        if (last == null) {
            return;
        }
        List<Row> rows = after(last.start, rowCount);
        if (rows.size() < rowCount) {
            pageLast();
        } else {
            show(rows.get(rowCount / 2).start);
        }
    }

    @Override
    void pageFirst() {
        show(getLast(after(0, rowCount / 2 + 1), 0));
    }

    @Override
    void pageLast() {
        List<Row> rows = before(memorySize.getAsInt(), rowCount - rowCount / 2);
        if (!rows.isEmpty()) {
            show(rows.get(0).start);
        }
    }

    @Override
    void pageCurrent() {
        show(-1);
    }

    @Override
    void pageAt(int currentLocation, int location) {
        if (location >= 0 && location < memorySize.getAsInt()) {
            show(location);
        }
    }

    /**
     * @return address in the middle row, or -1 if it is the current instruction
     */
    int getShownLocation() {
        getPage();
        return shown;
    }

    private void show(int location) {
        shown = location == currentLocation.getAsInt() ? -1 : location;
        shownUntilMove = -1;
        refresh();
    }

    private Map.Entry<Integer, Integer> findExpanded(int location) {
        Map.Entry<Integer, Integer> run = expanded.floorEntry(location);
        return run != null && location < run.getValue() ? run : null;
    }

    private static int getLast(List<Row> rows, int otherwise) {
        return rows.isEmpty() ? otherwise : rows.get(rows.size() - 1).start;
    }

    private Page getPage() {
        return getPage(currentLocation.getAsInt());
    }

    private Page getPage(int current) {
        Page known = page;
        if (known == null || known.current != current) {
            if (shownUntilMove >= 0 && shownUntilMove != current) {
                shown = -1;
                shownUntilMove = -1;
            }
            int middle = shown < 0 ? current : shown;
            int middleRow = rowCount / 2;
            Row[] rows = new Row[rowCount];
            List<Row> above = before(middle, middleRow);
            List<Row> below = after(middle, rowCount - middleRow);
            for (int i = 0; i < above.size(); i++) {
                rows[middleRow - above.size() + i] = above.get(i);
            }
            for (int i = 0; i < below.size(); i++) {
                rows[middleRow + i] = below.get(i);
            }
            known = new Page(current, middle, rows, middleRow - above.size(), middleRow + below.size());
            page = known;
        }
        return known;
    }

    /**
     * @return rows from an address, at most the given number of them
     */
    private List<Row> after(int from, int count) {
        List<Row> rows = new ArrayList<>(count);
        walk(from, memorySize.getAsInt(), count, rows::add);
        return rows;
    }

    /**
     * @return the last rows before an address, at most the given number of them
     */
    private List<Row> before(int to, int count) {
        if (count == 0) {
            return List.of();
        }
        for (long cells = CELLS_PER_ROW * (long) (count + UNRELIABLE_ROWS); ; cells *= 4) {
            int from = (int) Math.max(0, to - cells);
            LastRows last = walkBefore(from, to, count);
            // If the last instruction does not end at the address, the walk started inside an instruction
            for (int i = 1; from > 0 && i <= MAX_SHIFT && last.end != to; i++) {
                LastRows shifted = walkBefore(from + i, to, count);
                last = shifted.end == to ? shifted : last;
            }
            if (from == 0 || last.found >= count + UNRELIABLE_ROWS) {
                return new ArrayList<>(last.rows);
            }
        }
    }

    private LastRows walkBefore(int from, int to, int count) {
        LastRows last = new LastRows(count);
        walk(from, to, Integer.MAX_VALUE, last);
        return last;
    }

    private void walk(int from, int to, int count, Consumer<Row> rows) {
        int current = currentLocation.getAsInt();
        int start = from;
        for (int found = 0; start < to && found < count; found++) {
            DecodedInstruction instruction = decode(start);
            int length = instruction == null ? 1 : instruction.getLength();
            int end = start + length;
            if (instruction != null && findExpanded(start) == null) {
                end = findEndOfRun(instruction, start, to);
                if (end > start + length) {
                    int boundary = findBoundary(start, end, current);
                    end = start + (boundary - start + length - 1) / length * length;
                }
            }
            rows.accept(new Row(start, end, length));
            start = end;
        }
    }

    private int findEndOfRun(DecodedInstruction instruction, int start, int to) {
        int length = instruction.getLength();
        int end = start + length;
        try {
            while (end < to && Objects.equals(memory.apply(end), memory.apply(end - length))) {
                end++;
            }
        } catch (IndexOutOfBoundsException ignored) {
            // the memory is smaller than the address space
        }
        end -= (end - start) % length;
        if (end > start + length) {
            // The same cells can mean something else at another address, e.g. a relative jump
            DecodedInstruction second = decode(start + length);
            if (second == null || !second.getText().equals(instruction.getText())) {
                return start + length;
            }
        }
        return end;
    }

    /**
     * @return the first address after the start where another row must begin, or the end
     */
    private int findBoundary(int start, int end, int current) {
        int boundary = closer(start, end, current);
        Integer nextExpanded = expanded.higherKey(start);
        if (nextExpanded != null) {
            boundary = Math.min(boundary, nextExpanded);
        }
        for (Annotation annotation : annotations.get(start, boundary)) {
            if (annotation.getKind() != Annotations.Kind.SOURCE) {
                boundary = closer(start, boundary, annotation.getStart());
                if (annotation.getKind() != Annotations.Kind.LABEL) {
                    boundary = closer(start, boundary, annotation.getEnd());
                }
            }
        }
        return boundary;
    }

    private static int closer(int start, int boundary, int candidate) {
        return candidate > start && candidate < boundary ? candidate : boundary;
    }

    /**
     * @return the instruction, or null if there is none
     */
    private DecodedInstruction decode(int location) {
        try {
            return decoder.decode(location);
        } catch (InvalidInstructionException | IndexOutOfBoundsException e) {
            return null;
        }
    }

    @Immutable
    private static final class Row {
        private final int start;
        private final int end;
        private final int length;

        Row(int start, int end, int length) {
            this.start = start;
            this.end = end;
            this.length = length;
        }

        int getRepeats() {
            return (end - start) / length;
        }
    }

    private static final class LastRows implements Consumer<Row> {
        private final int count;
        private final ArrayDeque<Row> rows = new ArrayDeque<>();
        private int found;
        private int end = -1; // address after the last row

        LastRows(int count) {
            this.count = count;
        }

        @Override
        public void accept(Row row) {
            rows.add(row);
            if (rows.size() > count) {
                rows.remove();
            }
            found++;
            end = row.end;
        }
    }

    @Immutable
    private static final class Page {
        private final int current;
        private final int middle;
        private final Row[] rows;
        private final int first; // the first row which is not empty
        private final int end; // row after the last one which is not empty

        Page(int current, int middle, Row[] rows, int first, int end) {
            this.current = current;
            this.middle = middle;
            this.rows = rows;
            this.first = first;
            this.end = end;
        }

        Row get(int row) {
            return row >= 0 && row < rows.length ? rows[row] : null;
        }

        int find(int location) {
            int low = first;
            int high = end - 1;
            while (low <= high) {
                int row = (low + high) >>> 1;
                if (rows[row].start > location) {
                    high = row - 1;
                } else if (row + 1 < end && rows[row + 1].start <= location) {
                    low = row + 1;
                } else {
                    boolean starts = location < rows[row].end && (location - rows[row].start) % rows[row].length == 0;
                    return starts ? row : -1;
                }
            }
            return -1;
        }
    }
}
