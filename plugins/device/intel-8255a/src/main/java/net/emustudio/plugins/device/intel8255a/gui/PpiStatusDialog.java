/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.intel8255a.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.intel8255a.Ppi8255A;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Font;
import java.awt.Window;
import java.util.Locale;

public final class PpiStatusDialog extends DialogBase {
    private final GUI gui;
    private final Ppi8255A.Snapshot status;

    public PpiStatusDialog(Window parent, GUI gui, Ppi8255A.Snapshot status) {
        super(parent, "Intel 8255A status", true);
        this.gui = gui;
        this.status = status;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap", "[grow]", "");
        panel.add(registers(), "growx");

        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(close);
        panel.add(close, "alignx right, gaptop 8");
        return panel;
    }

    private JPanel registers() {
        JPanel panel = gui.section("Registers", "fillx, wrap 5, gapy 2lp", "[]12[]12[]12[]16[grow]", "");
        panel.add(gui.labelBold("Offset"));
        panel.add(gui.labelBold("Register"));
        panel.add(gui.labelBold("Value"));
        panel.add(gui.labelBold("Output latch"));
        panel.add(gui.labelBold("Configuration"));

        int groupAMode = Math.min(2, (status.controlWord >>> 5) & 3);
        int groupBMode = (status.controlWord >>> 2) & 1;
        register(panel, "0", "Port A", status.portA, hex(status.portALatch),
                groupAMode == 2 ? "Bidirectional" : portDirection(groupAMode, 4));
        register(panel, "1", "Port B", status.portB, hex(status.portBLatch), portDirection(groupBMode, 1));
        String portC = "Upper " + direction(3) + " / lower " + direction(0);
        if (groupAMode != 0 || groupBMode != 0) portC = "Free pins · " + portC;
        register(panel, "2", "Port C", status.portC, hex(status.portCLatch), portC);
        register(panel, "3", "Control", status.controlWord, "—",
                "Group A mode " + groupAMode + " · Group B mode " + groupBMode);
        return panel;
    }

    private void register(JPanel panel, String offset, String name, int value, String latch, String configuration) {
        panel.add(data(offset));
        panel.add(gui.label(name));
        panel.add(data(hex(value)));
        panel.add(data(latch));
        panel.add(gui.label(configuration));
    }

    private String portDirection(int mode, int bit) {
        return (mode == 0 ? "Direct " : "Strobed ") + direction(bit);
    }

    private String direction(int bit) {
        return (status.controlWord & (1 << bit)) != 0 ? "input" : "output";
    }

    private JLabel data(String value) {
        JLabel label = gui.label(value);
        label.setFont(new Font(Font.MONOSPACED, Font.PLAIN, label.getFont().getSize()));
        return label;
    }

    private static String hex(int value) {
        return String.format(Locale.ROOT, "%02Xh", value);
    }
}
