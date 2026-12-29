/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Window;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the modes and counts of the channels.
 */
final class StatusWindow {
    private static final int REFRESH_MILLIS = 100;
    private static final String[] MODES = {
            "0: Interrupt on terminal count", "1: Hardware one-shot", "2: Rate generator",
            "3: Square wave", "4: Software strobe", "5: Hardware strobe"
    };
    private static final List<Column> COLUMNS = List.of(
            Column.of("Channel").length(7), Column.of("Mode").length(MODES[0].length()), Column.of("Counting").length(8),
            Column.of("Count").length(6), Column.of("Register").length(8), Column.of("Binary").length(19)
    );

    private final Pit8253 controller;
    private final Window window;
    private final Table table;
    private volatile List<Pit8253.ChannelStatus> channels;
    private ScheduledExecutorService refreshing; // null if the window is closed

    StatusWindow(String title, GUI gui, Pit8253 controller) {
        this.controller = Objects.requireNonNull(controller);
        this.channels = controller.snapshot();
        this.window = gui.window(title);
        this.table = window.table(new ChannelsModel()).wholeRows().grow();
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
                Thread thread = new Thread(runnable, "pc-pit-status");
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
        channels = controller.snapshot();
        table.update();
    }

    private final class ChannelsModel implements TableModel {

        @Override
        public int getRowCount() {
            return channels.size();
        }

        @Override
        public List<Column> getColumns() {
            return COLUMNS;
        }

        @Override
        public Cell getCell(int row, int column) {
            return Cell.of(getText(row, channels.get(row), column));
        }

        private String getText(int row, Pit8253.ChannelStatus status, int column) {
            switch (column) {
                case 0:
                    return Integer.toString(row);
                case 1:
                    return MODES[status.mode];
                case 2:
                    return status.bcd ? "BCD" : "Binary";
                case 3:
                    return Integer.toString(status.count);
                case 4:
                    return Numbers.formatHex(status.registerValue, 16);
                default:
                    return Integer.toBinaryString(status.registerValue | 0x10000).substring(1)
                            .replaceAll("(.{4})(?=.)", "$1 ");
            }
        }
    }
}
