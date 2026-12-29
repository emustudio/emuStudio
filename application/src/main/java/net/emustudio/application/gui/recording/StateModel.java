/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.recording;

import net.emustudio.application.recording.Page;
import net.emustudio.application.recording.RecordingHeader;
import net.emustudio.application.recording.Step;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;

import java.util.*;

/**
 * State of the computer before and after a step, or before and after folded steps.
 */
final class StateModel implements TableModel {
    private static final int COLUMN_AFTER = 2;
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

        Map<String, Row> reads = new LinkedHashMap<>();
        Map<String, Row> writes = new LinkedHashMap<>();
        List<Row> transfers = new ArrayList<>();
        Set<String> interrupts = new LinkedHashSet<>();
        long cycles = 0;
        for (Step step : steps) {
            for (Step.Access read : step.getReads()) {
                String name = StepText.read(header, read);
                reads.remove(name);
                reads.put(name, new Row(name, "", read.getValue().orElseThrow().toString(), false, null, read.getFrom()));
            }
            for (Step.Access write : step.getWrites()) {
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
        rows.addAll(reads.values());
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
    }

    void clear() {
        rows = List.of();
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
    public String getText(int rowIndex, int columnIndex) {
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

    @Override
    public Set<Style> getStyle(int rowIndex, int columnIndex) {
        return (columnIndex == COLUMN_AFTER && rows.get(rowIndex).changed) ? Set.of(Style.BOLD) : Set.of();
    }

    @Override
    public String getTooltip(int rowIndex, int columnIndex) {
        Row row = rows.get(rowIndex);
        if (row.toolTip != null) {
            return row.toolTip;
        }
        return row.memoryAddress >= 0 ? "Double-click to find the previous write to this address" : "";
    }

    static final class Row {
        final String name;
        final String before;
        final String after;
        final boolean changed;
        final String toolTip;
        final int memoryAddress;

        /**
         * @param memoryAddress address of the read or written memory cell, or -1
         */
        Row(String name, String before, String after, boolean changed, String toolTip, int memoryAddress) {
            this.name = name;
            this.before = before;
            this.after = after;
            this.changed = changed;
            this.toolTip = toolTip;
            this.memoryAddress = memoryAddress;
        }
    }
}
