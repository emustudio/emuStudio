/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Window;

import java.util.Objects;
import java.util.StringJoiner;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the registers and the register stack of the coprocessor.
 */
final class StatusWindow {
    private static final int REFRESH_MILLIS = 150;
    private static final int REGISTERS = 8;
    private static final int TAG_EMPTY = 3;
    private static final String[] TAGS = {"Valid", "Zero", "Special", "Empty"};
    private static final String[] EXCEPTIONS = {
            "invalid operation", "denormal operand", "division by zero", "overflow", "underflow", "precision"
    };
    private static final String[] COLUMNS = {"Register", "Value", "Tag"};
    private static final int[] COLUMN_LENGTHS = {8, 22, 8};

    private final NumericCoprocessor coprocessor;
    private final Window window;
    private final Label state;
    private final Label words;
    private final Label exceptions;
    private final Table table;
    private volatile NumericCoprocessor.Snapshot snapshot;
    private ScheduledExecutorService refreshing; // null if the window is closed

    StatusWindow(String title, GUI gui, NumericCoprocessor coprocessor) {
        this.coprocessor = Objects.requireNonNull(coprocessor);
        this.snapshot = coprocessor.snapshot();
        this.window = gui.window(title);
        this.state = window.label("");
        this.words = window.label("").style(Style.MONOSPACE);
        this.exceptions = window.label("");
        this.table = window.table(new StackModel()).wholeRows().grow();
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
                Thread thread = new Thread(runnable, "i8087-status");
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
        NumericCoprocessor.Snapshot current = coprocessor.snapshot();
        snapshot = current;
        if (coprocessor.isInstalled()) {
            state.text((current.busy() ? "Busy" : "Idle") + (current.interrupt ? ", interrupt requested" : ""));
        } else {
            state.text("Not installed (see the settings)");
        }
        words.text("Control " + Numbers.formatHex(current.control, 16)
                + "  Status " + Numbers.formatHex(current.status, 16)
                + "  Tags " + Numbers.formatHex(current.tags, 16)
                + "  Top " + current.top);
        exceptions.text("Exceptions: " + formatExceptions(current.status));
        table.update();
    }

    private static String formatExceptions(int status) {
        StringJoiner names = new StringJoiner(", ").setEmptyValue("none");
        for (int bit = 0; bit < EXCEPTIONS.length; bit++) {
            if ((status & (1 << bit)) != 0) {
                names.add(EXCEPTIONS[bit]);
            }
        }
        return names.toString();
    }

    private final class StackModel implements TableModel {

        @Override
        public int getRowCount() {
            return REGISTERS;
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
        public String getText(int row, int column) {
            NumericCoprocessor.Snapshot current = snapshot;
            switch (column) {
                case 0:
                    return "ST(" + row + ")";
                case 1:
                    ExtendedReal value = current.register(row);
                    return current.tag(row) == TAG_EMPTY ? ""
                            : String.format("%04X %016X", value.signExponent, value.significand);
                default:
                    return TAGS[current.tag(row)];
            }
        }

        @Override
        public int getColumnLength(int column) {
            return COLUMN_LENGTHS[column];
        }
    }
}
