/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.recording;

import net.emustudio.application.recording.Page;
import net.emustudio.application.recording.RecordingHeader;
import net.emustudio.application.recording.Step;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Steps of one page. Instructions which repeat can be folded to one row.
 */
final class StepsModel implements TableModel {
    static final int COLUMN_INDEX = 0;
    static final int COLUMN_ADDRESS = 1;
    static final int COLUMN_INSTRUCTION = 2;
    static final int COLUMN_CHANGES = 3;
    private static final List<Column> COLUMNS = List.of(
            Column.of("#").numeric(), Column.of("Address"), Column.of("Instruction"), Column.of("Reads and changes")
    );
    private static final int MAX_PERIOD = 16;
    private static final int MIN_REPEATS = 3;
    private static final int MAX_INSTRUCTION_LENGTH = 32;

    private RecordingHeader header;
    private Page page;
    private List<Row> rows = List.of();
    private List<Column> columns = COLUMNS;

    void show(RecordingHeader header, Page page, boolean fold) {
        this.header = header;
        this.page = page;
        this.rows = rows(page.getSteps(), fold);
        updateLengths();
    }

    void clear() {
        header = null;
        page = null;
        rows = List.of();
        updateLengths();
    }

    private void updateLengths() {
        columns = List.of(
                COLUMNS.get(COLUMN_INDEX).length(maxLength(COLUMN_INDEX)),
                COLUMNS.get(COLUMN_ADDRESS).length(maxLength(COLUMN_ADDRESS)),
                COLUMNS.get(COLUMN_INSTRUCTION).length(Math.min(maxLength(COLUMN_INSTRUCTION), MAX_INSTRUCTION_LENGTH)),
                COLUMNS.get(COLUMN_CHANGES)
        );
    }

    private int maxLength(int column) {
        int length = COLUMNS.get(column).getName().length();
        for (int row = 0; row < rows.size(); row++) {
            length = Math.max(length, getText(row, column).length());
        }
        return length;
    }

    Page getPage() {
        return page;
    }

    Row getRow(int row) {
        return rows.get(row);
    }

    /**
     * @param index index of a step on the page
     * @return row which shows the step, or -1
     */
    int rowOf(long index) {
        if (page == null) {
            return -1;
        }
        long position = index - page.getFirstIndex();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).first <= position && position <= rows.get(i).last) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public List<Column> getColumns() {
        return columns;
    }

    @Override
    public Cell getCell(int rowIndex, int columnIndex) {
        Cell cell = Cell.of(getText(rowIndex, columnIndex)).tooltip(getTooltip(rowIndex, columnIndex));
        if (rows.get(rowIndex).isFold()) {
            return cell.style(Style.MUTED);
        }
        return (columnIndex == COLUMN_INDEX && rowIndex > 0 && isSeparated(rowIndex)) ? cell.style(Style.WARNING) : cell;
    }

    private String getText(int rowIndex, int columnIndex) {
        Row row = rows.get(rowIndex);
        List<Step> steps = page.getSteps();
        Step first = steps.get(row.first);
        if (!row.isFold()) {
            switch (columnIndex) {
                case COLUMN_INDEX:
                    return String.format(Locale.ROOT, "%,d", first.getIndex());
                case COLUMN_ADDRESS:
                    return header.formatAddress(first.getAddress());
                case COLUMN_INSTRUCTION:
                    return first.getInstruction();
                default:
                    return StepText.changes(header, first);
            }
        }
        switch (columnIndex) {
            case COLUMN_INDEX:
                return String.format(Locale.ROOT, "%,d", first.getIndex());
            case COLUMN_ADDRESS:
                return header.formatAddress(first.getAddress());
            case COLUMN_INSTRUCTION:
                return row.period == 1 ? "instruction above" : row.period + " instructions above";
            default:
                return String.format(Locale.ROOT, "repeated %,d× more", row.repeats);
        }
    }

    private String getTooltip(int rowIndex, int columnIndex) {
        if (rows.get(rowIndex).isFold()) {
            return describeFold(rowIndex) + "\nTurn folding off to see each instruction.";
        }
        if (isSeparated(rowIndex)) {
            return page.getSteps().get(rows.get(rowIndex).first).getGap().isEmpty()
                    ? "It does not follow the previous recorded instruction"
                    : "It does not follow the previous recorded instruction; registers changed in between";
        }
        return columnIndex == COLUMN_CHANGES ? getText(rowIndex, columnIndex) : "";
    }

    private boolean isSeparated(int rowIndex) {
        return page.getSteps().get(rows.get(rowIndex).first).isDiscontinuous();
    }

    /**
     * @return for example "Instructions 10–39 at 0x000C–0x0010 repeat the 3 instructions above."
     */
    String describeFold(int rowIndex) {
        Row row = rows.get(rowIndex);
        List<Step> steps = page.getSteps();
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int i = row.first; i < row.first + row.period; i++) {
            low = Math.min(low, steps.get(i).getAddress());
            high = Math.max(high, steps.get(i).getAddress());
        }
        return String.format(Locale.ROOT, "Instructions %,d–%,d at %s repeat the %s above.",
                steps.get(row.first).getIndex(), steps.get(row.last).getIndex(), StepText.range(header, low, high),
                row.period == 1 ? "instruction" : row.period + " instructions");
    }

    /**
     * Rows of steps. If a block of up to 16 instructions repeats at least 3 times, the block is shown once and the
     * repetitions are folded to one row.
     */
    static List<Row> rows(List<Step> steps, boolean fold) {
        List<Row> rows = new ArrayList<>();
        int i = 0;
        while (i < steps.size()) {
            int bestPeriod = 0;
            int bestRepeats = 0;
            for (int period = 1; fold && period <= MAX_PERIOD && i + MIN_REPEATS * period <= steps.size(); period++) {
                int repeats = repeats(steps, i, period);
                if (repeats >= MIN_REPEATS && repeats * period > bestRepeats * bestPeriod) {
                    bestPeriod = period;
                    bestRepeats = repeats;
                }
            }
            if (bestPeriod == 0) {
                rows.add(new Row(i, i, 0, 0));
                i++;
            } else {
                for (int j = 0; j < bestPeriod; j++) {
                    rows.add(new Row(i + j, i + j, 0, 0));
                }
                int end = i + bestRepeats * bestPeriod;
                rows.add(new Row(i + bestPeriod, end - 1, bestPeriod, bestRepeats - 1));
                i = end;
            }
        }
        return rows;
    }

    private static int repeats(List<Step> steps, int start, int period) {
        int repeats = 1;
        int next = start + period;
        while (next + period <= steps.size() && repeatsBlock(steps, start, next, period)) {
            repeats++;
            next += period;
        }
        return repeats;
    }

    private static boolean repeatsBlock(List<Step> steps, int block, int candidate, int period) {
        for (int j = 0; j < period; j++) {
            Step step = steps.get(candidate + j);
            if (step.isDiscontinuous() || !step.isRepeatOf(steps.get(block + j))) {
                return false;
            }
        }
        return true;
    }

    /**
     * A step, or folded repetitions of steps. Positions are on the page.
     */
    static final class Row {
        final int first;
        final int last;
        final int period;
        final int repeats;

        Row(int first, int last, int period, int repeats) {
            this.first = first;
            this.last = last;
            this.period = period;
            this.repeats = repeats;
        }

        boolean isFold() {
            return period > 0;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Row)) {
                return false;
            }
            Row row = (Row) o;
            return first == row.first && last == row.last && period == row.period && repeats == row.repeats;
        }

        @Override
        public int hashCode() {
            return first * 31 + last;
        }

        @Override
        public String toString() {
            return isFold() ? first + ".." + last + " (" + period + "×" + repeats + ")" : String.valueOf(first);
        }
    }
}
