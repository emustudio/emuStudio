/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.Locale;
import java.util.function.Supplier;

/** Register, flag, and clock view for an Intel 8088 or 8086. */
public final class StatusPanel extends JPanel {
    private static final String[] NAMES = {
            "AX", "CX", "DX", "BX", "SP", "BP", "SI", "DI", "ES", "CS", "SS", "DS", "IP", "FLAGS", "PC"
    };
    private static final String[] FLAGS = {"OF", "DF", "IF", "TF", "SF", "ZF", "AF", "PF", "CF"};
    private static final int[] FLAG_BITS = {11, 10, 9, 8, 7, 6, 4, 2, 0};
    private final JTextField[] values = new JTextField[NAMES.length];
    private final JLabel[] flagValues = new JLabel[FLAGS.length];
    private final JLabel state = new JLabel(), measured = new JLabel();
    private final Timer refresh;

    /**
     * Create the status view for one CPU.
     * @param model displayed CPU model
     * @param gui emuStudio component factory
     * @param context run state and frequency source
     * @param registers current register snapshot in display order
     */
    public StatusPanel(String model, GUI gui, CPUContext context, Supplier<int[]> registers) {
        super(new BorderLayout(0, 8));
        setBorder(BorderFactory.createTitledBorder("Intel " + model));
        JPanel registerPanel = new JPanel(new GridLayout(0, 4, 8, 2));
        for (int i = 0; i < NAMES.length; i++) {
            registerPanel.add(gui.labelBold(NAMES[i]));
            values[i] = gui.textField("", 5);
            values[i].setEditable(false);
            values[i].setFont(new Font(Font.MONOSPACED, Font.PLAIN, values[i].getFont().getSize()));
            registerPanel.add(values[i]);
        }
        add(registerPanel, BorderLayout.NORTH);
        JPanel flags = new JPanel(new GridLayout(2, FLAGS.length, 2, 2));
        flags.setBorder(BorderFactory.createTitledBorder("Flags"));
        for (String flag : FLAGS) {
            JLabel label = gui.label(flag);
            label.setHorizontalAlignment(SwingConstants.CENTER);
            flags.add(label);
        }
        for (int i = 0; i < flagValues.length; i++) {
            flagValues[i] = new JLabel("0", SwingConstants.CENTER);
            flags.add(flagValues[i]);
        }
        add(flags, BorderLayout.CENTER);

        JPanel run = new JPanel(new GridLayout(0, 2, 8, 2));
        run.setBorder(BorderFactory.createTitledBorder("Run"));
        run.add(gui.label("State"));
        run.add(state);
        run.add(gui.label("Configured clock"));
        run.add(gui.label(context.getCPUFrequency() + " kHz"));
        run.add(gui.label("Measured clock"));
        run.add(measured);
        add(run, BorderLayout.SOUTH);
        showRegisters(registers.get());
        updateRun(context);
        refresh = new Timer(1000, event -> updateRun(context));
        context.addCPUListener(new CPUContext.CPUListener() {
            @Override public void runStateChanged(CPU.RunState state) { }

            @Override public void internalStateChanged() {
                int[] captured = registers.get();
                SwingUtilities.invokeLater(() -> {
                    showRegisters(captured);
                    updateRun(context);
                });
            }
        });
    }

    private void showRegisters(int[] registers) {
        for (int i = 0; i < values.length; i++) {
            values[i].setText(String.format(Locale.ROOT, i == 14 ? "%05X" : "%04X", registers[i]));
        }
        for (int i = 0; i < FLAGS.length; i++) flagValues[i].setText(Integer.toString((registers[13] >>> FLAG_BITS[i]) & 1));
    }

    private void updateRun(CPUContext context) {
        state.setText(context.getRunState().toString());
        float khz = context.getCpuFrequencyKhz();
        measured.setText(Float.isNaN(khz) ? "—" : String.format(Locale.ROOT, "%.2f kHz", khz));
    }

    @Override public void addNotify() { super.addNotify(); refresh.start(); }
    @Override public void removeNotify() { refresh.stop(); super.removeNotify(); }
}
