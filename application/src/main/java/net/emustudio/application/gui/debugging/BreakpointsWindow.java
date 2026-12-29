/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.AnnotationRefresh;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Window;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import javax.swing.*;

/**
 * Lists all breakpoints, also those of plugins. The user adds and removes his own, and jumps to any of them. The list
 * follows changes, also while the CPU runs. Everything runs in the UI thread.
 */
public final class BreakpointsWindow {
    private static final String TITLE = "Breakpoints";
    private static final List<Column> COLUMNS = List.of(
            Column.of("Address"), Column.of("Label"), Column.of("Source"), Column.of("Set by"), Column.of("Note")
    );

    private final AnnotationStore annotations;
    private final AnnotationOwners owners;
    private final EmulationController controller;
    private final Dialogs dialogs;
    private final IntFunction<String> formatAddress;
    private final int addressSpaceSize;
    private final Runnable afterJump;
    private final Executor uiThread;
    private final AnnotationRefresh refresh;

    private final Window window;
    private final Table table;
    private final Button remove;
    private final Button jump;
    private List<Row> rows = List.of();
    private Annotation selected;

    /**
     * @param formatAddress    formats an address as the debugger does
     * @param addressSpaceSize number of addresses of the CPU
     * @param afterJump        called after the CPU jumped to a breakpoint
     * @param uiThread         runs actions later in the UI thread
     */
    public BreakpointsWindow(GUI gui, AnnotationStore annotations, AnnotationOwners owners,
                             EmulationController controller, Dialogs dialogs, IntFunction<String> formatAddress,
                             int addressSpaceSize, Runnable afterJump, Executor uiThread) {
        this.annotations = Objects.requireNonNull(annotations);
        this.owners = Objects.requireNonNull(owners);
        this.controller = Objects.requireNonNull(controller);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.formatAddress = Objects.requireNonNull(formatAddress);
        this.addressSpaceSize = addressSpaceSize;
        this.afterJump = Objects.requireNonNull(afterJump);
        this.uiThread = Objects.requireNonNull(uiThread);
        this.refresh = new AnnotationRefresh(this::reload, uiThread);

        this.window = gui.window(TITLE);
        window.label("The CPU stops before an instruction with a breakpoint.\n"
                + "You can remove only your own breakpoints.").style(Style.MUTED);
        this.table = window.table(new RowsModel()).grow();
        table.onSelect((row, column) -> select(row));
        table.onOpen((row, column) -> jump());
        Panel buttons = window.row();
        buttons.button("Add...", this::add);
        this.remove = buttons.button("Remove", this::remove);
        this.jump = buttons.button("Jump", this::jump)
                .tooltip("Make the instruction at the breakpoint the next one");
        buttons.label("").grow();
        buttons.button("Close", window::close);
        window.onClose(() -> annotations.removeListener(refresh));
    }

    public void show() {
        if (!window.isOpen()) {
            annotations.addListener(refresh);
            reload();
        }
        window.show();
    }

    private void reload() {
        rows = annotations.getAll(Annotations.Kind.BREAKPOINT).stream()
                .map(breakpoint -> new Row(
                        breakpoint, annotations.get(breakpoint.getStart(), breakpoint.getStart() + 1)
                ))
                .collect(Collectors.toList());
        table.update();
        if (table.getSelectedRow() >= 0) {
            keepSelection();
        }
        updateButtons();
    }

    /**
     * Selects the same breakpoint after the rows changed, or its neighbour if it was removed.
     */
    private void keepSelection() {
        int index = Math.min(table.getSelectedRow(), rows.size() - 1);
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).breakpoint == selected) {
                index = i;
            }
        }
        selected = (index < 0) ? null : rows.get(index).breakpoint;
        if (index >= 0) {
            table.select(index, Math.max(0, table.getSelectedColumn()));
        }
    }

    private void select(int row) {
        selected = (row >= 0 && row < rows.size()) ? rows.get(row).breakpoint : null;
        updateButtons();
    }

    private void updateButtons() {
        boolean mine = selected != null && AnnotationOwners.isUser(selected);
        remove.enabled(mine);
        remove.tooltip((mine || selected == null) ? "" : "Only the plugin which added the breakpoint can remove it");
        jump.enabled(selected != null);
    }

    private void add() {
        dialogs.readInteger("Address:", "Add breakpoint", 0).ifPresent(address -> {
            if (address < 0 || address >= addressSpaceSize) {
                dialogs.showError("The address must be from 0 to " + formatAddress.apply(addressSpaceSize - 1) + ".",
                        "Add breakpoint");
            } else {
                annotations.setUserBreakpoint(address, true);
            }
        });
    }

    private void remove() {
        if (selected != null && AnnotationOwners.isUser(selected)) {
            annotations.remove(selected);
        }
    }

    private void jump() {
        if (selected == null) {
            return;
        }
        controller.setInstructionLocation(selected.getStart()).whenComplete(
                (result, error) -> uiThread.execute(() -> {
                    if (error == null) {
                        afterJump.run();
                    } else {
                        Throwable cause = (error instanceof CompletionException) ? error.getCause() : error;
                        dialogs.showError("Cannot jump: " + cause.getMessage(), TITLE);
                    }
                })
        );
    }

    private static String describe(SourceCodePosition position) {
        Path file = position.getFile();
        return Optional.ofNullable(file.getFileName()).orElse(file) + ":" + position.getLine();
    }

    private final class Row {
        final Annotation breakpoint;
        final String[] texts;

        Row(Annotation breakpoint, List<Annotation> atStart) {
            this.breakpoint = breakpoint;
            int start = breakpoint.getStart();
            String address = formatAddress.apply(start);
            if (breakpoint.getEnd() - start > 1) {
                address += " - " + formatAddress.apply(breakpoint.getEnd() - 1);
            }
            String label = atStart.stream()
                    .filter(a -> a.getKind() == Annotations.Kind.LABEL && !a.getText().isBlank())
                    .map(Annotation::getText)
                    .collect(Collectors.joining(", "));
            String source = atStart.stream()
                    .filter(a -> a.getKind() == Annotations.Kind.SOURCE)
                    .flatMap(a -> a.getSource().stream())
                    .findFirst()
                    .map(BreakpointsWindow::describe)
                    .orElse("");
            this.texts = new String[]{address, label, source, owners.nameOf(breakpoint), breakpoint.getText()};
        }
    }

    private final class RowsModel implements TableModel {

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public List<Column> getColumns() {
            return COLUMNS;
        }

        @Override
        public Cell getCell(int row, int column) {
            return Cell.of(rows.get(row).texts[column]);
        }
    }
}
