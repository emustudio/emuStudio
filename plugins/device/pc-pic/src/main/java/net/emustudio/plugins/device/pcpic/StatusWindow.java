/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Window;

import java.util.Objects;
import java.util.Set;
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
        public int getColumnCount() {
            return COLUMN_HEX + 1;
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? "Register" : column == COLUMN_HEX ? "Value" : "IRQ " + irq(column);
        }

        @Override
        public String getText(int row, int column) {
            if (column == 0) {
                return REGISTERS[row];
            }
            return column == COLUMN_HEX ? Numbers.formatHex(registers[row], 8) : isSet(row, column) ? "1" : "0";
        }

        @Override
        public int getColumnLength(int column) {
            return column == 0 ? 10 : 5;
        }

        @Override
        public Set<Style> getStyle(int row, int column) {
            if (column == 0 || column == COLUMN_HEX) {
                return Set.of();
            }
            return isSet(row, column) ? Set.of(Style.BOLD) : Set.of(Style.MUTED);
        }

        private boolean isSet(int row, int column) {
            return (registers[row] & (1 << irq(column))) != 0;
        }

        private int irq(int column) {
            return COLUMN_HEX - 1 - column;
        }
    }
}
