/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.recording;

import net.emustudio.application.recording.Page;
import net.emustudio.application.recording.RecordingHeader;
import net.emustudio.application.recording.Step;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Steps of one page. Instructions which repeat can be folded to one row.
 */
final class StepsModel extends AbstractTableModel {
    static final int COLUMN_INDEX = 0;
    static final int COLUMN_ADDRESS = 1;
    static final int COLUMN_INSTRUCTION = 2;
    static final int COLUMN_CHANGES = 3;
    private static final String[] COLUMNS = {"#", "Address", "Instruction", "Changes"};
    private static final int MAX_PERIOD = 16;
    private static final int MIN_REPEATS = 3;

    private RecordingHeader header;
    private Page page;
    private List<Row> rows = List.of();

    void show(RecordingHeader header, Page page, boolean fold) {
        this.header = header;
        this.page = page;
        this.rows = rows(page.getSteps(), fold);
        fireTableDataChanged();
    }

    void clear() {
        header = null;
        page = null;
        rows = List.of();
        fireTableDataChanged();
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
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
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
