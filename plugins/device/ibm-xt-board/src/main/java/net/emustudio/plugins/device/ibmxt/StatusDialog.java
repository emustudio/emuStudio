/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.awt.Font;
import java.nio.file.Path;
import java.util.Locale;

final class StatusDialog extends DialogBase {
    private static final String[] SW1_DISPLAYS = {"None / EGA", "CGA 40×25", "CGA 80×25", "MDA 80×25"};

    private final GUI gui;
    private final Path firmware;
    private final int clockKhz;
    private final XtBoard.Status status;

    StatusDialog(JFrame parent, GUI gui, Path firmware, int clockKhz, XtBoard.Status status) {
        super(parent, "IBM PC/XT motherboard status", true);
        this.gui = gui;
        this.firmware = firmware;
        this.clockKhz = clockKhz;
        this.status = status;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap 2", "[grow]12[grow]", "");
        panel.add(hardware(), "span, growx");
        panel.add(switches(), "grow, gaptop 6");
        panel.add(portBFlags(), "grow, gaptop 6");
        panel.add(ppiPorts(), "span, growx, gaptop 6");

        JPanel timing = gui.section("PIT timing", "fillx", "[]8[]24[]8[grow]", "");
        timing.add(gui.label("Phase"));
        timing.add(data(status.pitPhase + " / 4 CPU cycles"));
        timing.add(gui.label("Channel 2 output"));
        timing.add(gui.label(status.pitOutput ? "High" : "Low"));
        panel.add(timing, "span, growx, gaptop 6");

        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(close);
        panel.add(gui.label("Snapshot taken when opened"), "gaptop 8");
        panel.add(close, "alignx right, gaptop 8");
        return panel;
    }

    private JPanel hardware() {
        JPanel panel = gui.section("Connected hardware", "fillx, wrap 3, gapy 2lp", "[]12[]16[grow,fill]", "");
        panel.add(gui.labelBold("Component"));
        panel.add(gui.labelBold("I/O ports"));
        panel.add(gui.labelBold("Status"));
        panel.add(gui.label("System BIOS"));
        panel.add(gui.label("—"));
        JLabel bios = firmware == null ? gui.label("No BIOS loaded") : data(firmware.getFileName().toString());
        if (firmware != null) bios.setToolTipText(firmware.toString());
        panel.add(bios, "wmax 240lp");
        hardwareRow(panel, "CPU bus", "—", String.format(Locale.ROOT, "%.3f MHz", clockKhz / 1000.0));
        hardwareRow(panel, "Conventional memory", "—", status.conventionalRamKiB + " KiB");
        hardwareRow(panel, "8237A DMA controller", "00h–0Fh, 81h–83h, 87h", "Connected");
        hardwareRow(panel, "8259A interrupt controller", "20h–21h", "Connected");
        hardwareRow(panel, "8253 timer", "40h–43h", "CPU clock ÷ 4");
        hardwareRow(panel, "8255 peripheral interface", "60h–63h", "Connected");
        hardwareRow(panel, "XT keyboard", "60h–61h", "IRQ 1");
        hardwareRow(panel, "PC speaker", "61h", bit(status.portB, 1) ? "Enabled" : "Muted");
        hardwareRow(panel, "Display adapter", status.monochrome ? "3B0h–3BFh" : "3D0h–3DFh",
                status.monochrome ? "MDA" : "CGA");
        hardwareRow(panel, "Floppy controller", "3F0h–3F7h", floppySlots() + " drive slots");
        hardwareRow(panel, "Fixed disk adapter", status.adapterInstalled ? "320h–323h" : "—",
                status.adapterInstalled ? "Installed" : "Inactive · no option ROM");
        return panel;
    }

    private void hardwareRow(JPanel panel, String component, String ports, String detail) {
        panel.add(gui.label(component));
        panel.add(data(ports));
        panel.add(gui.label(detail));
    }

    private JPanel switches() {
        JPanel panel = gui.section("DIP switches (SW1)", "fillx, wrap 3, gapy 2lp", "[]8[]8[grow]", "");
        panel.add(data(hex(status.switches)), "span, wrap");
        switchRow(panel, 0, "Boot", bit(status.switches, 0) ? "Normal boot" : "Loop POST");
        switchRow(panel, 1, "8087", bit(status.switches, 1) ? "Installed" : "Absent");
        switchPair(panel, 2, "Planar RAM", XtBoard.planarRamKiB(status.conventionalRamKiB) + " KiB");
        switchPair(panel, 4, "Display", SW1_DISPLAYS[(status.switches >>> 4) & 3]);
        switchPair(panel, 6, "Floppy", Integer.toString(floppySlots()));
        return panel;
    }

    private void switchRow(JPanel panel, int bit, String name, String detail) {
        panel.add(data(Integer.toString(bit + 1)));
        panel.add(gui.label(name));
        panel.add(gui.label(switchPosition(bit) + " · " + detail));
    }

    private void switchPair(JPanel panel, int bit, String name, String detail) {
        panel.add(data((bit + 1) + "–" + (bit + 2)));
        panel.add(gui.label(name));
        panel.add(gui.label(switchPosition(bit) + " / " + switchPosition(bit + 1) + " · " + detail));
    }

    private String switchPosition(int bit) {
        return bit(status.switches, bit) ? "Open" : "Closed";
    }

    private int floppySlots() {
        return 1 + ((status.switches >>> 6) & 3);
    }

    private JPanel portBFlags() {
        JPanel panel = gui.section("PPI port B flags", "fillx, wrap 3, gapy 2lp", "[]8[grow]8[]", "");
        flag(panel, 0, "PIT channel 2 gate", bit(status.portB, 0) ? "High" : "Low");
        flag(panel, 1, "Speaker data", bit(status.portB, 1) ? "Enabled" : "Disabled");
        flag(panel, 2, "Unused", "—");
        flag(panel, 3, "SW1 bank at port C", bit(status.portB, 3) ? "5–8" : "1–4");
        flag(panel, 4, "RAM parity check", checkFlag(4));
        flag(panel, 5, "I/O channel check", checkFlag(5));
        flag(panel, 6, "Keyboard clock", bit(status.portB, 6) ? "Released" : "Held low");
        flag(panel, 7, "Port A input", bit(status.portB, 7) ? "SW1 · latch cleared" : "Keyboard scan code");
        return panel;
    }

    private void flag(JPanel panel, int bit, String name, String detail) {
        JLabel value = data(bit + (bit(status.portB, bit) ? "=1" : "=0"));
        value.getAccessibleContext().setAccessibleName("Bit " + value.getText());
        panel.add(value);
        panel.add(gui.label(name));
        panel.add(gui.label(detail));
    }

    private String checkFlag(int bit) {
        return bit(status.portB, bit) ? "Disabled" : "Enabled";
    }

    private JPanel ppiPorts() {
        JPanel panel = gui.section("8255 PPI registers", "fillx, wrap 4, gapy 2lp", "[]12[]12[]16[grow]", "");
        panel.add(gui.labelBold("Port"));
        panel.add(gui.labelBold("Register"));
        panel.add(gui.labelBold("Value"));
        panel.add(gui.labelBold("Programmed mode / source"));
        String portA = bit(status.mode, 4)
                ? (bit(status.portB, 7) ? "Input · SW1" : "Input · keyboard scan code")
                : "Output · latch";
        port(panel, "60h", "A", status.portA, portA + " (latch " + hex(status.portALatch) + ")");
        port(panel, "61h", "B", status.portB, "System control · " + direction(1));
        port(panel, "62h", "C", status.portC, "Upper " + direction(3) + " / lower " + direction(0)
                + " · SW1, PIT and error latches");
        int groupAMode = Math.min(2, (status.mode >>> 5) & 3);
        int groupBMode = (status.mode >>> 2) & 1;
        port(panel, "63h", "Control", status.mode, "Group A mode " + groupAMode + " · Group B mode " + groupBMode);
        return panel;
    }

    private void port(JPanel panel, String address, String register, int value, String detail) {
        panel.add(data(address));
        panel.add(gui.label(register));
        panel.add(data(hex(value)));
        panel.add(gui.label(detail));
    }

    private String direction(int bit) {
        return bit(status.mode, bit) ? "input" : "output";
    }

    private JLabel data(String value) {
        JLabel label = gui.label(value);
        label.setFont(new Font(Font.MONOSPACED, Font.PLAIN, label.getFont().getSize()));
        return label;
    }

    private static String hex(int value) {
        return String.format(Locale.ROOT, "%02Xh", value);
    }

    private static boolean bit(int value, int bit) {
        return (value & (1 << bit)) != 0;
    }
}
