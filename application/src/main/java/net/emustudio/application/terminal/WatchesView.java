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
package net.emustudio.application.terminal;

import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.debugging.Watch;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.TextField;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Expressions entered by the user, with their values. Values are not updated while the CPU runs. A value which differs
 * from its value at the previous stop of the emulation is bold. Watches are not saved.
 * <p>
 * Watches are changed and evaluated in the worker thread of the screen; the table shows a snapshot.
 */
@ThreadSafe
final class WatchesView {
    private static final int EXPRESSION = 0;
    private static final int VALUE = 1;
    private static final int EXPRESSION_LENGTH = 12;

    private final DebuggingImpl debugging;
    private final Executor worker;
    private final List<Watch> watches = new ArrayList<>(); // only in the worker
    private boolean running; // only in the worker

    private volatile Snapshot snapshot = new Snapshot(List.of(), false);
    private TextField field;
    private Table table;
    private Button remove;

    WatchesView(DebuggingImpl debugging, Executor worker) {
        this.debugging = Objects.requireNonNull(debugging);
        this.worker = Objects.requireNonNull(worker);
    }

    void build(Container<?> container) {
        Panel row = container.row();
        field = row.textField("").grow().tooltip("Expression, e.g. hex(pc) or a + 1; Enter adds it");
        field.onEnter(this::add);
        remove = row.button("Remove", this::removeSelected).tooltip("Removes the selected watch").enabled(false);
        table = container.table(new Model()).grow().tooltip("Edit an expression to change it; empty removes it");
    }

    /**
     * While the CPU runs, values are shown as they were before. Worker thread only.
     */
    void emulationStarted() {
        running = true;
        publish();
    }

    /**
     * Called each time the emulation stops, also after a step or a reset. Worker thread only.
     */
    void emulationStopped() {
        running = false;
        watches.forEach(Watch::stop);
        publish();
    }

    /**
     * Evaluates the watches again, unless the CPU runs. Worker thread only.
     */
    void refresh() {
        if (!running) {
            watches.forEach(Watch::evaluate);
            publish();
        }
    }

    private void add(String text) {
        String source = text.strip();
        if (source.isEmpty()) {
            return;
        }
        field.text("");
        worker.execute(() -> {
            watches.add(newWatch(source));
            publish();
        });
    }

    private void removeSelected() {
        Snapshot shown = snapshot;
        int row = table.getSelectedRow();
        if (row >= 0 && row < shown.watches.size()) {
            Watch watch = shown.watches.get(row);
            worker.execute(() -> {
                watches.remove(watch);
                publish();
            });
        }
    }

    private void change(Watch old, String text) {
        String source = text.strip();
        worker.execute(() -> {
            int index = watches.indexOf(old);
            if (index < 0) {
                return;
            }
            if (source.isEmpty()) {
                watches.remove(index);
            } else if (!source.equals(old.getExpression().getSource())) {
                watches.set(index, newWatch(source));
            }
            publish();
        });
    }

    private Watch newWatch(String source) {
        Watch watch = new Watch(debugging.compileOrInvalid(source));
        if (!running) {
            watch.stop();
        }
        return watch;
    }

    private void publish() {
        snapshot = new Snapshot(watches, running);
        remove.enabled(!watches.isEmpty());
        table.update();
    }

    @Immutable
    private static final class Snapshot {
        final List<Watch> watches;
        final List<Evaluation> values;
        final List<Boolean> changed;
        final boolean running;

        Snapshot(List<Watch> watches, boolean running) {
            List<Evaluation> newValues = new ArrayList<>();
            List<Boolean> newChanged = new ArrayList<>();
            for (Watch watch : watches) {
                newValues.add(watch.getValue());
                newChanged.add(watch.isChanged());
            }
            this.watches = List.copyOf(watches);
            this.values = List.copyOf(newValues);
            this.changed = List.copyOf(newChanged);
            this.running = running;
        }
    }

    private final class Model implements TableModel {

        @Override
        public int getRowCount() {
            return snapshot.watches.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return (column == EXPRESSION) ? "Expression" : "Value";
        }

        @Override
        public int getColumnLength(int column) {
            return (column == EXPRESSION) ? EXPRESSION_LENGTH : 0;
        }

        // The snapshot may change after the table read the number of rows; rows which are gone are empty.
        @Override
        public String getText(int row, int column) {
            Snapshot shown = snapshot;
            if (row >= shown.watches.size()) {
                return "";
            }
            return (column == EXPRESSION)
                    ? shown.watches.get(row).getExpression().getSource()
                    : shown.values.get(row).getText();
        }

        @Override
        public Set<Style> getStyle(int row, int column) {
            Snapshot shown = snapshot;
            Set<Style> style = EnumSet.of(Style.MONOSPACE);
            if (column == VALUE && row < shown.watches.size()) {
                if (shown.values.get(row).isError()) {
                    style.add(Style.ERROR);
                } else if (shown.changed.get(row) && !shown.running) {
                    style.add(Style.BOLD);
                }
                if (shown.running) {
                    style.add(Style.MUTED);
                }
            }
            return style;
        }

        @Override
        public boolean isEditable(int row, int column) {
            return column == EXPRESSION;
        }

        @Override
        public void setText(int row, int column, String text) {
            Snapshot shown = snapshot;
            if (column == EXPRESSION && row < shown.watches.size()) {
                change(shown.watches.get(row), text);
            }
        }
    }
}
