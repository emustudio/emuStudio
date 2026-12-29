/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the interrupt vectors and registers of the controller.
 */
final class StatusWindow {
    private static final int REFRESH_MILLIS = 100;
    private static final String[] REGISTERS = {"Requested", "Masked", "In service"};
    private static final int COLUMN_HEX = 9;
    private static final List<Column> COLUMNS = columns();

    private final Pic8259 controller;
    private final Window window;
    private final Label vectors;
    private final Table table;
    private volatile int[] registers = new int[REGISTERS.length];
    private ScheduledExecutorService refreshing; // null if the window is closed

    StatusWindow(String title, GUI gui, Pic8259 controller) {
        this.controller = Objects.requireNonNull(controller);
        this.window = gui.window(title);
        this.vectors = window.label("").style(Style.MONOSPACE);
        this.table = window.table(new RegistersModel()).wholeRows().grow();
        window.onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    void show() {
        refresh();
        window.show();
        if (refreshing == null) {
            refreshing = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "pc-pic-status");
                thread.setDaemon(true);
                return thread;
            });
            refreshing.scheduleWithFixedDelay(this::refresh, REFRESH_MILLIS, REFRESH_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    private void closed() {
        if (refreshing != null) {
            refreshing.shutdownNow();
            refreshing = null;
        }
    }

    private void refresh() {
        int base = controller.vectorBase();
        registers = controller.registers();
        vectors.text("Vectors " + Numbers.formatHex(base, 8) + " - " + Numbers.formatHex(base + 7, 8));
        table.update();
    }

    private final class RegistersModel implements TableModel {

        @Override
        public int getRowCount() {
            return REGISTERS.length;
        }

        @Override
        public List<Column> getColumns() {
            return COLUMNS;
        }

        @Override
        public Cell getCell(int row, int column) {
            if (column == 0) {
                return Cell.of(REGISTERS[row]);
            }
            if (column == COLUMN_HEX) {
                return Cell.of(Numbers.formatHex(registers[row], 8));
            }
            return isSet(row, column) ? Cell.of("1").style(Style.BOLD) : Cell.of("0").style(Style.MUTED);
        }

        private boolean isSet(int row, int column) {
            return (registers[row] & (1 << irq(column))) != 0;
        }
    }

    private static List<Column> columns() {
        List<Column> columns = new ArrayList<>();
        columns.add(Column.of("Register").length(10));
        for (int column = 1; column < COLUMN_HEX; column++) {
            columns.add(Column.of("IRQ " + irq(column)).length(5));
        }
        columns.add(Column.of("Value").length(5));
        return List.copyOf(columns);
    }

    private static int irq(int column) {
        return COLUMN_HEX - 1 - column;
    }
}
