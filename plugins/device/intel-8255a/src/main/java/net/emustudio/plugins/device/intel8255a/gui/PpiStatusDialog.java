/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.intel8255a.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.intel8255a.Ppi8255A;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;
import java.util.function.IntUnaryOperator;

import static net.emustudio.plugins.device.intel8255a.Ppi8255A.CONTROL;
import static net.emustudio.plugins.device.intel8255a.Ppi8255A.PORT_A;

/**
 * Live view of the 8255A registers.
 */
public final class PpiStatusDialog extends DialogBase {
    private static final String[] REGISTERS = {"Port A", "Port B", "Port C", "Control"};

    private final GUI gui;
    private final Ppi8255A ppi;
    private final IntUnaryOperator inputPins;
    private final Timer refreshTimer = new Timer(100, event -> refresh());
    private final JLabel[] values = new JLabel[REGISTERS.length];
    private final JLabel[] latches = new JLabel[REGISTERS.length];
    private final JLabel[] configurations = new JLabel[REGISTERS.length];

    /**
     * @param inputPins levels that peripherals currently drive on port A, B or C
     */
    public PpiStatusDialog(Window parent, GUI gui, Ppi8255A ppi, IntUnaryOperator inputPins) {
        super(parent, "Intel 8255A status", false);
        this.gui = gui;
        this.ppi = ppi;
        this.inputPins = inputPins;
        buildContent();
    }

    private static String[] configuration(int control) {
        int groupAMode = Math.min(2, (control >>> 5) & 3);
        int groupBMode = (control >>> 2) & 1;
        String portC = "Upper " + direction(control, 3) + " / lower " + direction(control, 0);
        return new String[]{
                groupAMode == 2 ? "Bidirectional" : portDirection(control, groupAMode, 4),
                portDirection(control, groupBMode, 1),
                (groupAMode != 0 || groupBMode != 0 ? "Free pins · " : "") + portC,
                "Group A mode " + groupAMode + " · Group B mode " + groupBMode
        };
    }

    private static String portDirection(int control, int mode, int bit) {
        return (mode == 0 ? "Direct " : "Strobed ") + direction(control, bit);
    }

    private static String direction(int control, int bit) {
        return (control & (1 << bit)) != 0 ? "input" : "output";
    }

    private static String hex(int value) {
        return String.format(Locale.ROOT, "%02Xh", value);
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel registers = gui.section("Registers", "fillx, wrap 5, gapy 2lp", "[]12[]12[]12[]16[grow]", "");
        for (String header : new String[]{"Offset", "Register", "Value", "Output latch", "Configuration"}) {
            registers.add(gui.labelBold(header));
        }
        for (int register = PORT_A; register <= CONTROL; register++) {
            values[register] = data("");
            latches[register] = data("—");
            configurations[register] = gui.label("");
            registers.add(data(Integer.toString(register)));
            registers.add(gui.label(REGISTERS[register]));
            registers.add(values[register]);
            registers.add(latches[register]);
            registers.add(configurations[register]);
        }
        refresh();

        JPanel panel = gui.panel("insets dialog, fillx, wrap", "[grow]", "");
        panel.add(registers, "growx");
        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(close);
        panel.add(close, "alignx right, gaptop 8");
        return panel;
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible) {
            refresh();
            refreshTimer.start();
        } else {
            refreshTimer.stop();
        }
        super.setVisible(visible);
    }

    @Override
    public void dispose() {
        refreshTimer.stop();
        super.dispose();
    }

    private void refresh() {
        int[] levels = new int[CONTROL];
        for (int port = PORT_A; port < CONTROL; port++) {
            levels[port] = inputPins.applyAsInt(port);
        }
        int[] registers = new int[CONTROL + 1];
        int[] outputLatches = new int[CONTROL];
        // Read everything under one lock so a refresh never mixes states of a running CPU.
        synchronized (ppi) {
            for (int port = PORT_A; port < CONTROL; port++) {
                registers[port] = ppi.peek(port, levels[port]);
                outputLatches[port] = ppi.outputLatch(port);
            }
            registers[CONTROL] = ppi.controlWord();
        }

        String[] configuration = configuration(registers[CONTROL]);
        for (int register = PORT_A; register <= CONTROL; register++) {
            values[register].setText(hex(registers[register]));
            if (register < CONTROL) latches[register].setText(hex(outputLatches[register]));
            configurations[register].setText(configuration[register]);
        }
        // Grow when a mode change produces a longer configuration text.
        if (isDisplayable() && getRootPane().getPreferredSize().width > getRootPane().getWidth()) pack();
    }

    private JLabel data(String value) {
        JLabel label = gui.label(value);
        label.setFont(new Font(Font.MONOSPACED, Font.PLAIN, label.getFont().getSize()));
        return label;
    }
}
