/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static net.emustudio.plugins.device.ibmxt.Ppi8255A.*;

/**
 * Window with the wiring of the board: connected hardware, switches and registers of the 8255A.
 */
final class StatusWindow {
    private static final int REFRESH_MILLIS = 100;
    private static final String[] DISPLAYS = {"None or EGA", "CGA, 40 columns", "CGA, 80 columns", "MDA, 80 columns"};

    private final XtBoard board;
    private final Window window;
    private final List<Rows> tables = new ArrayList<>();
    private ScheduledExecutorService refreshing; // null if the window is closed

    StatusWindow(String title, GUI gui, XtBoard board) {
        this.board = Objects.requireNonNull(board);
        this.window = gui.window(title);
        Tabs tabs = window.tabs();
        addTable(tabs, "Hardware", this::hardware, "Component", "I/O ports", "Status");
        addTable(tabs, "Switches SW1", this::switches, "Switch", "Position", "Meaning");
        addTable(tabs, "Port B", this::portB, "Bit", "Value", "Function", "Meaning");
        addTable(tabs, "8255A", this::ppi, "Register", "Value", "Output latch", "Configuration");
        window.onClose(this::closed);
    }

    private void addTable(Tabs tabs, String title, Supplier<String[][]> content, String... columns) {
        Rows rows = new Rows(content, columns);
        rows.table = tabs.tab(title).table(rows).wholeRows().grow();
        tables.add(rows);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    void show() {
        refresh();
        window.show();
        if (refreshing == null) {
            refreshing = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "ibm-xt-board-status");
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
        tables.forEach(Rows::refresh);
    }

    private String[][] hardware() {
        XtBoard.Status status = board.snapshot();
        return new String[][]{
                {"Conventional memory", "", status.conventionalRamKiB + " KiB"},
                {"8237A DMA controller", "00h - 0Fh, 81h - 83h, 87h", "Connected"},
                {"8259A interrupt controller", "20h - 21h", "Connected"},
                {"8253 timer", "40h - 43h", "Output 2 is " + (status.pitOutput ? "high" : "low")},
                {"8255A peripheral interface", "60h - 63h", "Connected"},
                {"Keyboard", "60h - 61h", "IRQ 1"},
                {"Speaker", "61h", isSet(status.portB, 1) ? "Enabled" : "Muted"},
                status.monochrome
                        ? new String[]{"Display adapter", "3B0h - 3BFh", "MDA"}
                        : new String[]{"Display adapter", "3D0h - 3DFh", "CGA"},
                {"Floppy disk controller", "3F0h - 3F7h", floppyDrives(status.switches) + " drives"},
                status.adapterInstalled
                        ? new String[]{"Fixed disk adapter", "320h - 323h", "Installed"}
                        : new String[]{"Fixed disk adapter", "", "Not installed (no option ROM)"},
        };
    }

    private String[][] switches() {
        XtBoard.Status status = board.snapshot();
        int switches = status.switches;
        return new String[][]{
                {"1", position(switches, 0), isSet(switches, 0) ? "Normal boot" : "Repeat the self-test"},
                {"2", position(switches, 1), isSet(switches, 1) ? "8087 is installed" : "No 8087"},
                {"3, 4", positions(switches, 2),
                        XtBoard.planarRamKiB(status.conventionalRamKiB) + " KiB of RAM on the board"},
                {"5, 6", positions(switches, 4), "Display: " + DISPLAYS[(switches >>> 4) & 3]},
                {"7, 8", positions(switches, 6), floppyDrives(switches) + " floppy drives"},
        };
    }

    private String[][] portB() {
        int value = board.snapshot().portB;
        return new String[][]{
                bit(value, 0, "Gate of timer channel 2", "High", "Low"),
                bit(value, 1, "Speaker", "Enabled", "Disabled"),
                bit(value, 2, "Unused", "", ""),
                bit(value, 3, "Switches at port C", "5 - 8", "1 - 4"),
                bit(value, 4, "RAM parity check", "Disabled", "Enabled"),
                bit(value, 5, "I/O channel check", "Disabled", "Enabled"),
                bit(value, 6, "Keyboard clock", "Released", "Held low"),
                bit(value, 7, "Keyboard latch", "Cleared", "Enabled"),
        };
    }

    private String[][] ppi() {
        Ppi8255A ppi = board.ppi();
        int[] levels = new int[CONTROL];
        for (int port = PORT_A; port < CONTROL; port++) {
            levels[port] = board.ppiInputPins(port);
        }
        int[] values = new int[CONTROL];
        int[] latches = new int[CONTROL];
        int control;
        synchronized (ppi) { // the CPU must not change it in the middle
            for (int port = PORT_A; port < CONTROL; port++) {
                values[port] = ppi.peek(port, levels[port]);
                latches[port] = ppi.outputLatch(port);
            }
            control = ppi.controlWord();
        }
        int modeA = Math.min(2, (control >>> 5) & 3);
        int modeB = (control >>> 2) & 1;
        return new String[][]{
                {"Port A", hex(values[PORT_A]), hex(latches[PORT_A]),
                        modeA == 2 ? "Bidirectional" : portDirection(control, modeA, 4)},
                {"Port B", hex(values[PORT_B]), hex(latches[PORT_B]), portDirection(control, modeB, 1)},
                {"Port C", hex(values[PORT_C]), hex(latches[PORT_C]),
                        "Upper " + direction(control, 3) + ", lower " + direction(control, 0)
                                + (modeA != 0 || modeB != 0 ? " (free pins)" : "")},
                {"Control", hex(control), "", "Group A mode " + modeA + ", group B mode " + modeB},
        };
    }

    private static String[] bit(int value, int bit, String function, String set, String clear) {
        return new String[]{Integer.toString(bit), isSet(value, bit) ? "1" : "0", function, isSet(value, bit) ? set : clear};
    }

    private static boolean isSet(int value, int bit) {
        return (value & (1 << bit)) != 0;
    }

    private static String position(int switches, int bit) {
        return isSet(switches, bit) ? "Off" : "On";
    }

    private static String positions(int switches, int bit) {
        return position(switches, bit) + ", " + position(switches, bit + 1);
    }

    private static int floppyDrives(int switches) {
        return 1 + ((switches >>> 6) & 3);
    }

    private static String portDirection(int control, int mode, int bit) {
        return (mode == 0 ? "Direct " : "Strobed ") + direction(control, bit);
    }

    private static String direction(int control, int bit) {
        return isSet(control, bit) ? "input" : "output";
    }

    private static String hex(int value) {
        return Numbers.formatHex(value, 8);
    }

    private static final class Rows implements TableModel {
        private final Supplier<String[][]> content;
        private final String[] columns;
        private volatile String[][] rows;
        private Table table;

        private Rows(Supplier<String[][]> content, String[] columns) {
            this.content = content;
            this.columns = columns;
            this.rows = content.get();
        }

        private void refresh() {
            rows = content.get();
            table.update();
        }

        @Override
        public int getRowCount() {
            return rows.length;
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public String getText(int row, int column) {
            return rows[row][column];
        }

        @Override
        public int getColumnLength(int column) {
            int length = columns[column].length();
            for (String[] row : rows) {
                length = Math.max(length, row[column].length());
            }
            return length;
        }
    }
}
