/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.Window;

import java.net.URL;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static net.emustudio.plugins.device.ibmxt.Ppi8255A.*;

/**
 * Window of the board. One tab has the connected hardware and the switches, the other one registers of the 8255A.
 */
final class StatusWindow {
    private static final int REFRESH_MILLIS = 100;
    private static final int TAB_MARGIN = 8;
    private static final int GROUP_GAP = 18;
    private static final int COLUMN_GAP = 48;

    private final Window window;
    private final BoardTab boardTab;
    private final PpiTab ppiTab;
    private ScheduledExecutorService refreshing; // null if the window is closed

    StatusWindow(String title, GUI gui, XtBoard board) {
        Objects.requireNonNull(board);
        this.window = gui.window(title);
        Tabs tabs = window.tabs().grow();
        this.boardTab = new BoardTab(tabs.tab("Board").margin(TAB_MARGIN), board);
        this.ppiTab = new PpiTab(tabs.tab("8255A").margin(TAB_MARGIN), board);
        window.onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    void show() {
        refresh(); // before the window computes its size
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
        boardTab.refresh();
        ppiTab.refresh();
    }

    private static Panel group(Panel parent, String title) {
        Panel group = parent.column();
        group.label(title).style(Style.BOLD);
        return group;
    }

    private static boolean isSet(int value, int bit) {
        return (value & (1 << bit)) != 0;
    }

    /**
     * Connected hardware and the switches which describe it to the BIOS.
     */
    private static final class BoardTab {
        private static final int SWITCHES = 8;
        private static final String[] DISPLAYS = {
                "Display: none or EGA", "Display: CGA, 40 columns", "Display: CGA, 80 columns", "Display: MDA, 80 columns"
        };
        private static final URL SWITCH_ON = StatusWindow.class.getResource("switch-on.svg");
        private static final URL SWITCH_OFF = StatusWindow.class.getResource("switch-off.svg");

        private final XtBoard board;
        private final Label memory;
        private final Label timer;
        private final Label speaker;
        private final Label floppy;
        private final Lamp[] switches = new Lamp[SWITCHES];
        private final SwitchRow boot;
        private final SwitchRow coprocessor;
        private final SwitchRow planarRam;
        private final SwitchRow display;
        private final SwitchRow drives;

        private BoardTab(Panel tab, XtBoard board) {
            this.board = board;
            XtBoard.Status status = board.snapshot();
            Panel columns = tab.row().gap(COLUMN_GAP);

            Panel hardware = columns.grid(3);
            hardware.label("System board").style(Style.BOLD);
            hardware.label("I/O ports").style(Style.MUTED);
            hardware.label("Status").style(Style.MUTED);
            memory = component(hardware, "Conventional memory", "-");
            connected(hardware, "8237A DMA controller", "00h - 0Fh, 81h - 83h, 87h");
            connected(hardware, "8259A interrupt controller", "20h - 21h");
            timer = component(hardware, "8253 timer", "40h - 43h");
            connected(hardware, "8255A peripheral interface", "60h - 63h");
            component(hardware, "Keyboard", "60h - 61h").text("IRQ 1");
            speaker = component(hardware, "Speaker", "61h");
            for (int i = 0; i < 3; i++) {
                hardware.label(" ");
            }
            hardware.label("Adapters").style(Style.BOLD);
            hardware.label("");
            hardware.label("");
            component(hardware, "Display adapter", status.monochrome ? "3B0h - 3BFh" : "3D0h - 3DFh")
                    .text(status.monochrome ? "MDA" : "CGA");
            floppy = component(hardware, "Floppy disk controller", "3F0h - 3F7h");
            if (status.adapterInstalled) {
                component(hardware, "Fixed disk adapter", "320h - 323h").text("Installed");
            } else {
                component(hardware, "Fixed disk adapter", "-").text("Not installed").style(Style.MUTED)
                        .tooltip("The adapter has no option ROM");
            }

            Panel configuration = columns.column().gap(GROUP_GAP);
            Panel block = group(configuration, "Switches SW1").row().gap(0);
            for (int i = 0; i < SWITCHES; i++) {
                switches[i] = block.lamp(Integer.toString(i + 1)).images(SWITCH_OFF, SWITCH_ON);
            }
            Panel meanings = configuration.grid(3);
            boot = new SwitchRow(meanings, "1");
            coprocessor = new SwitchRow(meanings, "2");
            planarRam = new SwitchRow(meanings, "3, 4");
            display = new SwitchRow(meanings, "5, 6");
            drives = new SwitchRow(meanings, "7, 8");
        }

        private static Label component(Panel grid, String name, String ports) {
            grid.label(name);
            grid.label(ports).style(Style.MONOSPACE, Style.MUTED);
            return grid.label("");
        }

        private static void connected(Panel grid, String name, String ports) {
            component(grid, name, ports).text("Connected").style(Style.MUTED);
        }

        private void refresh() {
            XtBoard.Status status = board.snapshot();
            int value = status.switches;
            int driveCount = 1 + ((value >>> 6) & 3);

            memory.text(status.conventionalRamKiB + " KiB");
            timer.text("Output 2 is " + (status.pitOutput ? "high" : "low"));
            speaker.text(isSet(status.portB, 1) ? "Enabled" : "Muted");
            floppy.text(driveCount + " drives");

            for (int i = 0; i < SWITCHES; i++) {
                switches[i].on(isOn(value, i));
            }
            boot.show(position(value, 0), isSet(value, 0) ? "Normal boot" : "Repeat the self-test");
            coprocessor.show(position(value, 1), isSet(value, 1) ? "8087 is installed" : "No 8087");
            planarRam.show(positions(value, 2),
                    XtBoard.planarRamKiB(status.conventionalRamKiB) + " KiB of RAM on the board");
            display.show(positions(value, 4), DISPLAYS[(value >>> 4) & 3]);
            drives.show(positions(value, 6), driveCount + " floppy drives");
        }

        // The BIOS reads a closed switch as 0
        private static boolean isOn(int switches, int index) {
            return !isSet(switches, index);
        }

        private static String position(int switches, int index) {
            return isOn(switches, index) ? "On" : "Off";
        }

        private static String positions(int switches, int index) {
            return position(switches, index) + ", " + position(switches, index + 1);
        }
    }

    private static final class SwitchRow {
        private final Label position;
        private final Label meaning;

        private SwitchRow(Panel grid, String switches) {
            grid.label(switches).style(Style.MUTED);
            this.position = grid.label("");
            this.meaning = grid.label("");
        }

        private void show(String position, String meaning) {
            this.position.text(position);
            this.meaning.text(meaning);
        }
    }

    /**
     * Registers of the 8255A and functions of port B.
     */
    private static final class PpiTab {
        private static final int BITS = 8;

        private final XtBoard board;
        private final RegisterRow[] ports = new RegisterRow[CONTROL];
        private final RegisterRow control;
        private final PortBRow[] functions;

        private PpiTab(Panel tab, XtBoard board) {
            this.board = board;
            Panel groups = tab.column().gap(GROUP_GAP);

            Panel registers = groups.row().grid(4 + BITS);
            registers.label("Registers").style(Style.BOLD);
            registers.label("Value").style(Style.MUTED);
            for (int bit = BITS - 1; bit >= 0; bit--) {
                registers.label(Integer.toString(bit)).style(Style.MUTED).center();
            }
            registers.label("Output latch").style(Style.MUTED);
            registers.label("Configuration").style(Style.MUTED);
            ports[PORT_A] = new RegisterRow(registers, "Port A");
            ports[PORT_B] = new RegisterRow(registers, "Port B");
            ports[PORT_C] = new RegisterRow(registers, "Port C");
            control = new RegisterRow(registers, "Control");

            Panel columns = group(groups, "Port B").row().gap(COLUMN_GAP);
            Panel upper = columns.grid(3);
            Panel lower = columns.grid(3);
            functions = new PortBRow[]{
                    new PortBRow(upper, 7, "Keyboard latch", "Cleared", "Enabled"),
                    new PortBRow(upper, 6, "Keyboard clock", "Released", "Held low"),
                    new PortBRow(upper, 5, "I/O channel check", "Disabled", "Enabled"),
                    new PortBRow(upper, 4, "RAM parity check", "Disabled", "Enabled"),
                    new PortBRow(lower, 3, "Switches at port C", "5 - 8", "1 - 4"),
                    new PortBRow(lower, 2, "Unused", "", ""),
                    new PortBRow(lower, 1, "Speaker", "Enabled", "Disabled"),
                    new PortBRow(lower, 0, "Gate of timer channel 2", "High", "Low"),
            };
        }

        private void refresh() {
            Ppi8255A ppi = board.ppi();
            int[] levels = new int[CONTROL];
            for (int port = PORT_A; port < CONTROL; port++) {
                levels[port] = board.ppiInputPins(port);
            }
            int[] values = new int[CONTROL];
            int[] latches = new int[CONTROL];
            int controlWord;
            int portB;
            synchronized (ppi) { // the CPU must not change it in the middle
                for (int port = PORT_A; port < CONTROL; port++) {
                    values[port] = ppi.peek(port, levels[port]);
                    latches[port] = ppi.outputLatch(port);
                }
                controlWord = ppi.controlWord();
                portB = ppi.outputPins(PORT_B);
            }
            int modeA = Math.min(2, (controlWord >>> 5) & 3);
            int modeB = (controlWord >>> 2) & 1;

            for (int port = PORT_A; port < CONTROL; port++) {
                ports[port].show(values[port], hex(latches[port]), configuration(port, controlWord, modeA, modeB));
            }
            control.show(controlWord, "", "Group A mode " + modeA + ", group B mode " + modeB);
            for (PortBRow function : functions) {
                function.show(portB);
            }
        }

        private static String configuration(int port, int control, int modeA, int modeB) {
            switch (port) {
                case PORT_A:
                    return modeA == 2 ? "Bidirectional" : portDirection(control, modeA, 4);
                case PORT_B:
                    return portDirection(control, modeB, 1);
                default:
                    return "Upper " + direction(control, 3) + ", lower " + direction(control, 0)
                            + (modeA != 0 || modeB != 0 ? " (free pins)" : "");
            }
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

        private static final class RegisterRow {
            private final Label value;
            private final Lamp[] bits = new Lamp[BITS];
            private final Label latch;
            private final Label configuration;

            private RegisterRow(Panel grid, String name) {
                grid.label(name);
                value = grid.label("").style(Style.MONOSPACE);
                for (int bit = BITS - 1; bit >= 0; bit--) {
                    bits[bit] = grid.lamp("").tooltip(name + ", bit " + bit);
                }
                latch = grid.label("").style(Style.MONOSPACE);
                configuration = grid.label("");
            }

            private void show(int value, String latch, String configuration) {
                this.value.text(hex(value));
                for (int bit = 0; bit < BITS; bit++) {
                    bits[bit].on(isSet(value, bit));
                }
                this.latch.text(latch);
                this.configuration.text(configuration);
            }
        }

        private static final class PortBRow {
            private final int bit;
            private final String set;
            private final String clear;
            private final Label meaning;

            private PortBRow(Panel grid, int bit, String function, String set, String clear) {
                this.bit = bit;
                this.set = set;
                this.clear = clear;
                grid.label("Bit " + bit).style(Style.MUTED);
                grid.label(function);
                this.meaning = grid.label("");
            }

            private void show(int portB) {
                meaning.text(isSet(portB, bit) ? set : clear);
            }
        }
    }
}
