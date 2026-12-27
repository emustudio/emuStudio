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
import net.emustudio.emulib.plugin.cpu.CPU;

import javax.swing.table.AbstractTableModel;
import java.util.*;

/**
 * State of the computer before and after a step, or before and after folded steps.
 */
final class StateModel extends AbstractTableModel {
    private static final String[] COLUMNS = {"Name", "Before", "After"};

    private List<Row> rows = List.of();

    void show(RecordingHeader header, Page page, StepsModel.Row selected, boolean showUnchanged) {
        List<Row> rows = new ArrayList<>();
        List<Step> steps = page.getSteps().subList(selected.first, selected.last + 1);
        Step first = steps.get(0);
        Step last = steps.get(steps.size() - 1);
        long[] before = page.getStateBefore(selected.first);
        long[] after = page.getStateAfter(selected.last);

        rows.add(new Row("pc", header.formatAddress(first.getAddress()), header.formatAddress(last.getNextAddress()),
                first.getAddress() != last.getNextAddress(), null, -1));
        Set<Integer> gap = new HashSet<>();
        for (int i = 0; i < first.getGap().size(); i++) {
            gap.add(first.getGap().register(i));
        }
        List<RecordingHeader.Register> registers = header.getRegisters();
        for (int r = 0; r < registers.size(); r++) {
            boolean changed = before[r] != after[r];
            if (changed || gap.contains(r) || showUnchanged) {
                rows.add(new Row(
                        registers.get(r).getName(), header.formatRegister(r, before[r]), header.formatRegister(r, after[r]),
                        changed, gap.contains(r) ? "It changed while instructions were not recorded" : null, -1
                ));
            }
        }

        Map<String, Row> writes = new LinkedHashMap<>();
        List<Row> transfers = new ArrayList<>();
        Set<String> interrupts = new LinkedHashSet<>();
        long cycles = 0;
        for (Step step : steps) {
            for (Step.Write write : step.getWrites()) {
                String location = StepText.location(header, write);
                writes.remove(location);
                writes.put(location, new Row(
                        location, "", write.getValue().map(Object::toString).orElse("changed"), true,
                        write.getValue().isPresent() ? null : "The memory changed at more addresses than are recorded",
                        write.getFrom()
                ));
            }
            for (Step.Transfer input : step.getInputs()) {
                transfers.add(new Row("in " + StepText.port(input), "", input.getValue().toString(), true, null, -1));
            }
            for (Step.Transfer output : step.getOutputs()) {
                transfers.add(new Row("out " + StepText.port(output), "", output.getValue().toString(), true, null, -1));
            }
            step.getInterrupt().ifPresent(interrupts::add);
            cycles += step.getCycles();
        }
        rows.addAll(writes.values());
        rows.addAll(transfers);
        for (String interrupt : interrupts) {
            rows.add(new Row("interrupt", "", interrupt, true, null, -1));
        }
        if (cycles != 0) {
            rows.add(new Row("cycles", "", String.format(Locale.ROOT, "%,d", cycles), false, null, -1));
        }
        if (last.getState() != CPU.RunState.STATE_RUNNING) {
            rows.add(new Row("CPU", "", last.getState().toString(), true, null, -1));
        }
        this.rows = rows;
        fireTableDataChanged();
    }

    void clear() {
        rows = List.of();
        fireTableDataChanged();
    }

    Row getRow(int row) {
        return rows.get(row);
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
        switch (columnIndex) {
            case 0:
                return row.name;
            case 1:
                return row.before;
            default:
                return row.after;
        }
    }

    static final class Row {
        final String name;
        final String before;
        final String after;
        final boolean changed;
        final String toolTip;
        final int writeAddress;

        /**
         * @param writeAddress address where the memory was written, or -1
         */
        Row(String name, String before, String after, boolean changed, String toolTip, int writeAddress) {
            this.name = name;
            this.before = before;
            this.after = after;
            this.changed = changed;
            this.toolTip = toolTip;
            this.writeAddress = writeAddress;
        }
    }
}
