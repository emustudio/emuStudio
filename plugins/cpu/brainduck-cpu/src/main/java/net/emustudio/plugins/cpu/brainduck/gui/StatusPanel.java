/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.brainduck.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.plugins.cpu.brainduck.CpuImpl;
import net.emustudio.plugins.cpu.brainduck.EmulatorEngine;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;

import javax.swing.*;
import java.awt.*;

import static net.emustudio.emulib.ui.Constants.*;

public class StatusPanel extends JPanel {
    private static final String INSTRUCTION_FALLOUT_STATUS = "stopped (instruction fallout)";

    private final GUI gui;
    private final ColumnsRepainter columnsRepainter = new ColumnsRepainter();
    private final MemoryTableModel tableModel;
    private final Byte[] memory;
    private final EmulatorEngine cpu;

    private final JLabel lblLoopLevel = new JLabel("0");
    private final JLabel lblRunState = new JLabel("stopped (breakpoint)");
    private final JLabel lblTime = new JLabel("0 ms");
    private final JTable tblMemory = new JTable();
    private final JTextField txtIP = readOnlyField("0");
    private final JTextField txtMemP = readOnlyField("0");
    private final JTextField txtP = readOnlyField("0");
    private final CPUContext cpuContext;
    private CPUContext.CPUListener cpuListener;
    private boolean listening;

    public StatusPanel(ByteMemoryContext memory, CpuImpl cpu, GUI gui, CPUContext execution) {
        this.gui = gui;
        this.cpuContext = execution;
        this.memory = memory.getRawMemory()[0];
        this.cpu = cpu.getEngine();
        this.tableModel = new MemoryTableModel(this.memory);

        initComponents();
        tblMemory.setModel(tableModel);
        tblMemory.getTableHeader().setReorderingAllowed(false);
        columnsRepainter.setMainColumn(2, tblMemory);

        observeCPU(new CPUStatusListener());
    }

    private static JTextField readOnlyField(String text) {
        JTextField field = new JTextField(text);
        field.setEditable(false);
        field.setFont(FONT_MONOSPACED);
        return field;
    }

    private void initComponents() {
        lblTime.setFont(lblTime.getFont().deriveFont(lblTime.getFont().getStyle() | java.awt.Font.BOLD));
        lblLoopLevel.setFont(lblLoopLevel.getFont().deriveFont(lblLoopLevel.getFont().getStyle() | java.awt.Font.BOLD));

        JPanel panelInternal = gui.section("Internal state", "insets dialog", "[][grow]6[]", "[][][]6[][][]");
        panelInternal.add(gui.label("IP:"));
        panelInternal.add(txtIP, "growx");
        panelInternal.add(gui.label("h"), "wrap");
        panelInternal.add(gui.label("P:"));
        panelInternal.add(txtP, "growx");
        panelInternal.add(gui.label("h"), "wrap");
        panelInternal.add(gui.label("*P:"));
        panelInternal.add(txtMemP, "growx");
        panelInternal.add(gui.label("h"), "wrap");
        panelInternal.add(new JSeparator(), "span, growx, h 2!, wrap");
        panelInternal.add(gui.label("Execution time:"));
        panelInternal.add(lblTime, "span, wrap");
        panelInternal.add(gui.label("Loop level:"));
        panelInternal.add(lblLoopLevel, "span");

        lblRunState.setFont(FONT_MONOSPACED_BIG_BOLD);
        lblRunState.setForeground(CPU_RUN_STATE_COLOR);
        lblRunState.setHorizontalAlignment(SwingConstants.CENTER);
        int runStateWidth = lblRunState.getFontMetrics(lblRunState.getFont()).stringWidth(INSTRUCTION_FALLOUT_STATUS);
        lblRunState.setMinimumSize(new Dimension(runStateWidth, lblRunState.getPreferredSize().height));

        JPanel panelRunState = gui.section("Run state", "insets dialog", "[grow]", "[]");
        panelRunState.add(lblRunState, "growx");

        tblMemory.setFont(FONT_MONOSPACED);
        tblMemory.setRowSelectionAllowed(false);

        JPanel panelMemory = gui.section("Memory view", "insets dialog", "[grow]", "[]0[]");
        panelMemory.add(tblMemory.getTableHeader(), "growx, wrap");
        panelMemory.add(tblMemory, "growx");

        setLayout(new BorderLayout());
        JPanel content = gui.panel("insets dialog", "[grow]", "[][][]");
        content.add(panelInternal, "growx, wrap");
        content.add(panelRunState, "growx, wrap");
        content.add(panelMemory, "growx");
        add(content, BorderLayout.CENTER);
    }

    private void observeCPU(CPUContext.CPUListener listener) {
        cpuListener = listener;
        cpuContext.addCPUListener(listener);
        listening = true;
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (!listening) {
            cpuContext.addCPUListener(cpuListener);
            listening = true;
        }
    }

    @Override
    public void removeNotify() {
        if (listening) cpuContext.removeCPUListener(cpuListener);
        listening = false;
        super.removeNotify();
    }

    private class CPUStatusListener implements CPUContext.CPUListener {
        private volatile long nanoStartTime;
        private CPU.RunState lastRunState;

        public void runStateChanged(CPU.RunState state) {
            if (state == lastRunState) return;
            lastRunState = state;
            long tmpNanoTime = 0;
            if (state != CPU.RunState.STATE_RUNNING && nanoStartTime != 0) {
                tmpNanoTime = System.nanoTime() - nanoStartTime;
                nanoStartTime = 0;
            }
            final long elapsed = tmpNanoTime;
            SwingUtilities.invokeLater(() -> {
                switch (state) {
                    case STATE_RUNNING:
                        lblRunState.setText("running");
                        lblTime.setText("N/A");
                        break;
                    case STATE_STOPPED_NORMAL:
                        lblRunState.setText("stopped (normal)");
                        break;
                    case STATE_STOPPED_BREAK:
                        lblRunState.setText("breakpoint");
                        break;
                    case STATE_STOPPED_ADDR_FALLOUT:
                        lblRunState.setText("stopped (address fallout)");
                        break;
                    case STATE_STOPPED_BAD_INSTR:
                        lblRunState.setText(INSTRUCTION_FALLOUT_STATUS);
                        break;
                }
                lblTime.setText(String.format("%.2f ms", (double) elapsed / 1000000.0));
            });
            if (state == CPU.RunState.STATE_RUNNING) {
                nanoStartTime = System.nanoTime();
            }
        }

        public void internalStateChanged() {
            int P = cpu.getP();
            int instruction = cpu.IP;
            int loopLevel = cpu.getLoopLevel();
            String cell;
            try {
                cell = String.format("%02X", memory[P] & 0xFF);
            } catch (ArrayIndexOutOfBoundsException e) {
                cell = "[unreachable]";
            }
            String cellText = cell;
            SwingUtilities.invokeLater(() -> {
                txtP.setText(String.format("%04X", P));
                txtIP.setText(String.format("%04X", instruction));
                lblLoopLevel.setText(String.valueOf(loopLevel));
                txtMemP.setText(cellText);
                tableModel.setP(P);
                columnsRepainter.repaint(tblMemory);
                tblMemory.revalidate();
                tblMemory.repaint();
            });
        }
    }
}
