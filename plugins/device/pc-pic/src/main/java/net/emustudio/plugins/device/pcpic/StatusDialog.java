/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.util.Locale;

final class StatusDialog extends DialogBase {
    private static final String[] REGISTERS = {"Request (IRR)", "Mask (IMR)", "In service (ISR)"};
    private static final String NIBBLE = "[sg bit, center]8[sg bit, center]8[sg bit, center]8[sg bit, center]";
    private static final String MUTED = "foreground: $Label.disabledForeground";

    private final GUI gui;
    private final Pic8259 controller;
    private final Timer refreshTimer = new Timer(100, event -> refresh());
    private final JLabel[] values = new JLabel[REGISTERS.length];
    private final JLabel[][] bits = new JLabel[REGISTERS.length][8];
    private JLabel vectors;
    private Font plain, bold;

    StatusDialog(JFrame parent, GUI gui, Pic8259 controller) {
        super(parent, "8259A PIC status", false);
        this.gui = gui;
        this.controller = controller;
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (isShowing()) {
                refresh();
                refreshTimer.start();
            } else {
                refreshTimer.stop();
            }
        });
        buildContent();
    }

    private static String hex(int value) {
        return String.format(Locale.ROOT, "%02Xh", value);
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, wrap 10", "[]24" + NIBBLE + "16" + NIBBLE + "24[right]", "");
        vectors = data();
        plain = vectors.getFont();
        bold = plain.deriveFont(Font.BOLD);
        panel.add(gui.label("Vectors"));
        panel.add(vectors, "span, alignx left, wrap 16");

        panel.add(muted("IRQ"), "alignx right");
        for (int irq = 7; irq >= 0; irq--) panel.add(muted(Integer.toString(irq)));
        panel.add(muted("Hex"));
        for (int row = 0; row < REGISTERS.length; row++) {
            panel.add(gui.label(REGISTERS[row]));
            for (int irq = 7; irq >= 0; irq--) panel.add(bits[row][irq] = data());
            panel.add(values[row] = data());
        }

        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(close);
        panel.add(close, "span, alignx right, gaptop 16");
        refresh();
        return panel;
    }

    private void refresh() {
        int base = controller.vectorBase();
        vectors.setText(hex(base) + "–" + hex(base + 7));
        int[] registers = controller.registers();
        for (int row = 0; row < registers.length; row++) {
            values[row].setText(hex(registers[row]));
            for (int irq = 0; irq < 8; irq++) {
                boolean set = (registers[row] & (1 << irq)) != 0;
                JLabel bit = bits[row][irq];
                bit.setText(set ? "1" : "0");
                bit.setFont(set ? bold : plain);
                bit.putClientProperty("FlatLaf.style", set ? null : MUTED);
            }
        }
    }

    private JLabel data() {
        JLabel label = gui.label("");
        label.setFont(new Font(Font.MONOSPACED, Font.PLAIN, label.getFont().getSize()));
        return label;
    }

    private JLabel muted(String text) {
        JLabel label = gui.label(text);
        label.putClientProperty("FlatLaf.style", MUTED);
        return label;
    }
}
