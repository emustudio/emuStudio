/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.view;

import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.debugging.Format;
import net.emustudio.application.debugging.Watch;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toolbar;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Expressions entered by the user, with their values. Values are not updated while the CPU runs. A value which differs
 * from its value at the previous stop of the emulation is bold.
 * <p>
 * Watches are changed and evaluated in one worker thread; the table shows a snapshot, so another thread can draw it.
 */
@ThreadSafe
public final class WatchesView {
    private static final int EXPRESSION = 0;
    private static final int VALUE = 1;
    private static final int EXPRESSION_LENGTH = 12;

    private final DebuggingImpl debugging;
    private final Executor worker;
    private final List<String> saved;
    private final Consumer<List<String>> onChange;
    private final List<Watch> watches = new ArrayList<>(); // only in the worker
    private boolean running; // only in the worker

    private volatile Snapshot snapshot = new Snapshot(List.of(), false);
    private TextField field;
    private Table table;
    private Choice<Format> format;
    private Button up;
    private Button down;
    private Button remove;

    /**
     * @param debugging compiles expressions
     * @param worker    runs changes made by the user in the worker thread
     * @param saved     expressions which are shown at first
     * @param onChange  accepts all expressions after the user changed any; called in the worker thread
     */
    public WatchesView(DebuggingImpl debugging, Executor worker, List<String> saved, Consumer<List<String>> onChange) {
        this.debugging = Objects.requireNonNull(debugging);
        this.worker = Objects.requireNonNull(worker);
        this.saved = List.copyOf(saved);
        this.onChange = Objects.requireNonNull(onChange);
    }

    /**
     * @param container container for the watches
     * @return row above the table; more buttons can be added to it
     */
    public Panel build(Container<?> container) {
        Panel row = container.row();
        field = row.textField("").grow().tooltip("Expression, e.g. hex(pc) or a + 1; Enter adds it");
        field.onEnter(this::add);
        table = container.table(new Model()).grow().tooltip("Edit an expression to change it; empty removes it")
                .onSelect((selectedRow, column) -> updateControls());
        Toolbar selected = container.toolbar();
        format = selected.choice("Format", List.of(Format.values()))
                .tooltip("Format of the selected watch")
                .onChange(this::changeFormat);
        up = selected.button("Up", () -> moveSelected(-1)).icon(GuiUtils.icon("move-up.svg"))
                .tooltip("Move the selected watch up");
        down = selected.button("Down", () -> moveSelected(1)).icon(GuiUtils.icon("move-down.svg"))
                .tooltip("Move the selected watch down");
        remove = selected.button("Remove", this::removeSelected).icon(GuiUtils.icon("remove.svg"))
                .tooltip("Remove the selected watch");
        updateControls();
        worker.execute(() -> {
            saved.forEach(source -> watches.add(newWatch(source)));
            publish();
        });
        return row;
    }

    /**
     * While the CPU runs, values are shown as they were before. Worker thread only.
     */
    public void emulationStarted() {
        running = true;
        publish();
    }

    /**
     * Called each time the emulation stops, also after a step or a reset. Worker thread only.
     */
    public void emulationStopped() {
        running = false;
        watches.forEach(Watch::stop);
        publish();
    }

    /**
     * Evaluates the watches again, unless the CPU runs. Worker thread only.
     */
    public void refresh() {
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
            changed();
        });
    }

    private Optional<Watch> getSelected() {
        List<Watch> shown = snapshot.watches;
        int row = table.getSelectedRow();
        return (row >= 0 && row < shown.size()) ? Optional.of(shown.get(row)) : Optional.empty();
    }

    private void removeSelected() {
        getSelected().ifPresent(watch -> worker.execute(() -> {
            watches.remove(watch);
            changed();
        }));
    }

    private void moveSelected(int offset) {
        getSelected().ifPresent(watch -> worker.execute(() -> {
            int from = watches.indexOf(watch);
            int to = from + offset;
            if (from >= 0 && to >= 0 && to < watches.size()) {
                Collections.swap(watches, from, to);
                changed();
                table.select(to, Math.max(0, table.getSelectedColumn()));
                updateControls();
            }
        }));
    }

    private void changeFormat(Format newFormat) {
        getSelected()
                .filter(watch -> watch.getExpression().getFormat().isPresent())
                .ifPresent(watch -> change(watch, watch.getExpression().withFormat(newFormat)));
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
            changed();
        });
    }

    private Watch newWatch(String source) {
        Watch watch = new Watch(debugging.compileOrInvalid(source));
        if (!running) {
            watch.stop();
        }
        return watch;
    }

    private void changed() {
        publish();
        onChange.accept(watches.stream().map(watch -> watch.getExpression().getSource()).collect(Collectors.toList()));
    }

    private void publish() {
        snapshot = new Snapshot(watches, running);
        table.update();
        updateControls();
    }

    private void updateControls() {
        Optional<Watch> selected = getSelected();
        Optional<Format> selectedFormat = selected.flatMap(watch -> watch.getExpression().getFormat());
        format.select(selectedFormat.orElse(Format.DEFAULT)).enabled(selectedFormat.isPresent());
        int row = table.getSelectedRow();
        up.enabled(selected.isPresent() && row > 0);
        down.enabled(selected.isPresent() && row < snapshot.watches.size() - 1);
        remove.enabled(selected.isPresent());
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
