/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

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
 * Window with the registers of the channels.
 */
final class StatusWindow {
    private static final int REFRESH_MILLIS = 100;
    private static final List<Column> COLUMNS = List.of(
            Column.of("Channel").length(7), Column.of("Address").length(7), Column.of("Count").length(7),
            Column.of("Masked").length(6), Column.of("Terminal count").length(14)
    );

    private final Dma8237 controller;
    private final Window window;
    private final Table table;
    private volatile Dma8237.ChannelStatus[] channels;
    private ScheduledExecutorService refreshing; // null if the window is closed

    StatusWindow(String title, GUI gui, Dma8237 controller) {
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
                Thread thread = new Thread(runnable, "pc-dma-status");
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
            return channels.length;
        }

        @Override
        public List<Column> getColumns() {
            return COLUMNS;
        }

        @Override
        public Cell getCell(int row, int column) {
            return Cell.of(getText(row, channels[row], column));
        }

        private String getText(int row, Dma8237.ChannelStatus status, int column) {
            switch (column) {
                case 0:
                    return Integer.toString(row);
                case 1:
                    return Numbers.formatHex((status.page << 16) | status.address, 20);
                case 2:
                    return Numbers.formatHex(status.count, 16);
                case 3:
                    return status.masked ? "Yes" : "No";
                default:
                    return status.terminalCount ? "Reached" : "No";
            }
        }
    }
}
