/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.terminal;

import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Status of the CPU: the status entries of plugins, by groups.
 * <p>
 * Values are evaluated in the worker thread of the screen. While the CPU runs, only entries which use just
 * {@code state} and {@code freq} are refreshed, about twice a second; other entries are blank.
 */
@ThreadSafe
final class StatusView {
    private static final long LIVE_REFRESH_MILLIS = 500;
    private static final String INDENT = " ";

    private final ScheduledExecutorService worker;
    private final boolean hasCpu;
    private final List<String> names = new ArrayList<>();
    private final List<DebuggingImpl.StatusEntry> rows = new ArrayList<>(); // null for the title of a group
    private final int nameLength;

    private volatile Evaluation[] values;
    // only in the worker
    private boolean running;
    private ScheduledFuture<?> liveRefresh;
    private Table table;

    StatusView(boolean hasCpu, List<DebuggingImpl.StatusEntry> entries, ScheduledExecutorService worker) {
        this.hasCpu = hasCpu;
        this.worker = Objects.requireNonNull(worker);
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
        this.nameLength = names.stream().mapToInt(String::length).max().orElse(0) + 1;
        Evaluation[] blank = new Evaluation[rows.size()];
        Arrays.fill(blank, Evaluation.BLANK);
        this.values = blank;
    }

    void build(Container<?> container) {
        if (rows.isEmpty()) {
            container.label(hasCpu ? "The CPU shows no values." : "The computer has no CPU.").style(Style.MUTED);
        } else {
            table = container.table(new Model()).grow().tooltip("Values at the current instruction");
        }
    }

    /**
     * Switches between refreshing only live entries while the CPU runs, and showing all of them. Worker thread only.
     */
    void setRunning(boolean running) {
        if (this.running == running) {
            return;
        }
        this.running = running;
        if (liveRefresh != null) {
            liveRefresh.cancel(false);
            liveRefresh = null;
        }
        if (running && !rows.isEmpty()) {
            liveRefresh = worker.scheduleWithFixedDelay(
                    this::refreshLive, LIVE_REFRESH_MILLIS, LIVE_REFRESH_MILLIS, TimeUnit.MILLISECONDS
            );
        }
        refresh();
    }

    /**
     * Shows current values. Worker thread only.
     */
    void refresh() {
        if (rows.isEmpty()) {
            return;
        }
        Evaluation[] newValues = new Evaluation[rows.size()];
        for (int row = 0; row < newValues.length; row++) {
            DebuggingImpl.StatusEntry entry = rows.get(row);
            boolean shown = entry != null && (!running || entry.getExpression().isLive());
            newValues[row] = shown ? entry.getExpression().evaluateCurrent() : Evaluation.BLANK;
        }
        values = newValues;
        table.update();
    }

    private void refreshLive() {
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
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return (column == 0) ? "Name" : "Value";
        }

        @Override
        public int getColumnLength(int column) {
            return (column == 0) ? nameLength : 0;
        }

        @Override
        public String getText(int row, int column) {
            return (column == 0) ? names.get(row) : values[row].getText();
        }

        @Override
        public Set<Style> getStyle(int row, int column) {
            if (rows.get(row) == null) {
                return Set.of(Style.BOLD);
            }
            if (column == 1) {
                return values[row].isError() ? Set.of(Style.MONOSPACE, Style.ERROR) : Set.of(Style.MONOSPACE);
            }
            return Set.of();
        }
    }
}
