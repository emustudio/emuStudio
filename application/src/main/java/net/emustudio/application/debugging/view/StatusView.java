/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.view;

import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Status of the CPU in a terminal: the status entries of plugins, by groups. The graphical interface has its own panel.
 * <p>
 * All methods must be called in one thread, which evaluates the values. The table shows a snapshot, so another thread
 * can draw it. While the CPU runs, only entries which use just {@code state} and {@code freq} are shown.
 */
public final class StatusView {
    /**
     * How often {@link #refreshLive()} should be called.
     */
    public static final int LIVE_REFRESH_MILLIS = 500;

    private static final String INDENT = " ";

    private final boolean hasCpu;
    private final List<String> names = new ArrayList<>();
    private final List<DebuggingImpl.StatusEntry> rows = new ArrayList<>(); // null for the title of a group
    private final List<Column> columns;

    private volatile Evaluation[] values;
    private boolean running;
    private Table table;

    /**
     * @param hasCpu  whether the computer has a CPU
     * @param entries status entries of plugins, in order
     */
    public StatusView(boolean hasCpu, List<DebuggingImpl.StatusEntry> entries) {
        this.hasCpu = hasCpu;
        Map<String, List<DebuggingImpl.StatusEntry>> groups = new LinkedHashMap<>();
        entries.forEach(e -> groups.computeIfAbsent(e.getGroup(), g -> new ArrayList<>()).add(e));
        for (Map.Entry<String, List<DebuggingImpl.StatusEntry>> group : groups.entrySet()) {
            names.add(group.getKey());
            rows.add(null);
            for (DebuggingImpl.StatusEntry entry : group.getValue()) {
                names.add(INDENT + entry.getLabel());
                rows.add(entry);
            }
        }
        int nameLength = names.stream().mapToInt(String::length).max().orElse(0) + 1;
        this.columns = List.of(Column.of("Name").length(nameLength), Column.of("Value"));
        Evaluation[] blank = new Evaluation[rows.size()];
        Arrays.fill(blank, Evaluation.BLANK);
        this.values = blank;
    }

    public void build(Container<?> container) {
        if (rows.isEmpty()) {
            container.label(hasCpu ? "The CPU shows no values." : "The computer has no CPU.").style(Style.MUTED);
        } else {
            table = container.table(new Model()).grow().tooltip("Values at the current instruction");
        }
    }

    /**
     * Switches between showing only live entries while the CPU runs, and showing all of them.
     */
    public void setRunning(boolean running) {
        if (this.running != running) {
            this.running = running;
            refresh();
        }
    }

    /**
     * Shows current values.
     */
    public void refresh() {
        if (rows.isEmpty()) {
            return;
        }
        Evaluation[] newValues = new Evaluation[rows.size()];
        for (int row = 0; row < newValues.length; row++) {
            DebuggingImpl.StatusEntry entry = rows.get(row);
            newValues[row] = (entry == null) ? Evaluation.BLANK : entry.evaluate(running);
        }
        values = newValues;
        table.update();
    }

    /**
     * Shows current values of live entries if the CPU runs.
     */
    public void refreshLive() {
        if (running) {
            refresh();
        }
    }

    private final class Model implements TableModel {

        @Override
        public int getRowCount() {
            return names.size();
        }

        @Override
        public List<Column> getColumns() {
            return columns;
        }

        @Override
        public Cell getCell(int row, int column) {
            Evaluation value = values[row];
            Cell cell = Cell.of((column == 0) ? names.get(row) : value.getText());
            if (rows.get(row) == null) {
                return cell.style(Style.BOLD);
            }
            if (column == 0) {
                return cell;
            }
            return value.isError() ? cell.style(Style.MONOSPACE, Style.ERROR) : cell.style(Style.MONOSPACE);
        }
    }
}
