/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import static net.emustudio.emulib.ui.Constants.CPU_RUN_STATE_COLOR;
import static net.emustudio.emulib.ui.Constants.FONT_MONOSPACED_BIG_BOLD;

/**
 * Register, flag, and clock view for an Intel 8088 or 8086.
 */
public final class StatusPanel extends JPanel {
    private static final String[] NAMES = {
            "AX", "CX", "DX", "BX", "SP", "BP", "SI", "DI", "ES", "CS", "SS", "DS", "IP", "FLAGS", "PC"
    };
    private static final String[] FLAGS = {"OF", "DF", "IF", "TF", "SF", "ZF", "AF", "PF", "CF"};
    private static final int[] FLAG_BITS = {11, 10, 9, 8, 7, 6, 4, 2, 0};
    private final JTextField[] values = new JTextField[NAMES.length];
    private final FlagsModel flagsModel = new FlagsModel();
    private final JLabel state = new JLabel();
    private final JLabel measured;
    private final JSpinner frequency;
    private final Timer refresh;

    /**
     * Create the status view for one CPU.
     *
     * @param gui             emuStudio component factory
     * @param context         run state and frequency source
     * @param registers       current register snapshot in display order
     * @param changeFrequency callback for a new target frequency in kHz
     */
    public StatusPanel(GUI gui, CPUContext context, Supplier<int[]> registers, IntConsumer changeFrequency) {
        super(new BorderLayout());
        JPanel registerPanel = gui.panel("insets dialog, wrap 4", "[][grow]6[][grow]", "");
        for (int i = 0; i < NAMES.length; i++) {
            registerPanel.add(gui.labelBold(NAMES[i]));
            values[i] = gui.textField("", 5);
            values[i].setEditable(false);
            values[i].setFont(new Font(Font.MONOSPACED, Font.PLAIN, values[i].getFont().getSize()));
            registerPanel.add(values[i], "growx");
        }
        JTable flags = new JTable(flagsModel);
        flags.setTableHeader(null);
        flags.setShowGrid(false);
        flags.setRowSelectionAllowed(false);
        flags.setFocusable(false);
        for (int i = 0; i < FLAGS.length; i++) {
            int width = flags.getFontMetrics(flags.getFont()).stringWidth(FLAGS[i]) + 12;
            flags.getColumnModel().getColumn(i).setPreferredWidth(width);
        }
        registerPanel.add(gui.label("Flags:"), "newline, span, wrap");
        registerPanel.add(flags, "span, growx");

        frequency = new JSpinner(new SpinnerNumberModel(context.getCPUFrequency(), 1, Integer.MAX_VALUE, 100));
        frequency.addChangeListener(event -> changeFrequency.accept((Integer) frequency.getValue()));
        state.setFont(FONT_MONOSPACED_BIG_BOLD);
        state.setForeground(CPU_RUN_STATE_COLOR);
        measured = gui.labelBold("");
        JPanel run = gui.section("Run control", "insets dialog", "[]6[grow]6[]", "[][][][]");
        run.add(state, "span, wrap");
        run.add(new JSeparator(), "span, growx, h 2!, wrap");
        run.add(gui.label("CPU frequency:"));
        run.add(frequency, "growx");
        run.add(gui.labelBold("kHz"), "wrap");
        run.add(gui.label("Runtime frequency:"));
        run.add(measured, "span, wrap");

        JPanel content = gui.panel("insets 0", "[grow]", "[]6[]");
        content.add(registerPanel, "growx, wrap");
        content.add(run, "growx");
        add(content, BorderLayout.NORTH);

        showRegisters(registers.get());
        showRunState(context.getRunState());
        updateFrequency(context);
        refresh = new Timer(1000, event -> updateFrequency(context));
        context.addCPUListener(new CPUContext.CPUListener() {
            @Override
            public void runStateChanged(CPU.RunState next) {
                SwingUtilities.invokeLater(() -> showRunState(next));
            }

            @Override
            public void internalStateChanged() {
                int[] captured = registers.get();
                SwingUtilities.invokeLater(() -> {
                    showRegisters(captured);
                    updateFrequency(context);
                });
            }
        });
    }

    private void showRegisters(int[] registers) {
        for (int i = 0; i < values.length; i++) {
            values[i].setText(String.format(Locale.ROOT, i == 14 ? "%05X" : "%04X", registers[i]));
        }
        flagsModel.update(registers[13]);
    }

    private void showRunState(CPU.RunState runState) {
        state.setText(runState.toString());
        frequency.setEnabled(runState != CPU.RunState.STATE_RUNNING);
    }

    private void updateFrequency(CPUContext context) {
        float khz = context.getCpuFrequencyKhz();
        measured.setText(Float.isNaN(khz) ? "N/A" : String.format(Locale.ROOT, "%.2f kHz", khz));
    }

    @Override
    public void addNotify() {
        super.addNotify();
        refresh.start();
    }

    @Override
    public void removeNotify() {
        refresh.stop();
        super.removeNotify();
    }

    private static final class FlagsModel extends AbstractTableModel {
        private int value;

        @Override
        public int getRowCount() {
            return 2;
        }

        @Override
        public int getColumnCount() {
            return FLAGS.length;
        }

        @Override
        public Object getValueAt(int row, int column) {
            return row == 0 ? FLAGS[column] : Integer.toString((value >>> FLAG_BITS[column]) & 1);
        }

        void update(int value) {
            this.value = value;
            fireTableRowsUpdated(1, 1);
        }
    }
}
