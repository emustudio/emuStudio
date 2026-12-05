/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.Dimension;
import java.awt.Font;
import java.util.Locale;
import java.util.StringJoiner;

final class StatusDialog extends DialogBase {
    private static final String[] TAGS = {"Valid", "Zero", "Special", "Empty"};
    private static final String[] EXCEPTIONS = {"Invalid operation", "Denormal operand", "Divide by zero",
            "Overflow", "Underflow", "Precision"};
    private static final String EMPTY = "—";

    private final GUI gui;
    private final NumericCoprocessor coprocessor;
    private final Timer refreshTimer = new Timer(150, event -> refresh());
    private final DefaultTableModel model = new DefaultTableModel(new String[]{"Stack", "Value (80-bit hex)", "Tag"}, 8) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private JLabel state, control, status, tags, top, interrupt, exceptions;

    StatusDialog(JFrame parent, GUI gui, NumericCoprocessor coprocessor) {
        super(parent, "Intel 8087 status", false);
        this.gui = gui;
        this.coprocessor = coprocessor;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap 4", "[][grow,fill][][grow,fill]", "");
        state = addField(panel, "Coprocessor", true);
        interrupt = addField(panel, "Interrupt", true);
        control = addField(panel, "Control word", false);
        status = addField(panel, "Status word", false);
        tags = addField(panel, "Tag word", false);
        top = addField(panel, "TOP", false);
        panel.add(gui.label("Exceptions"));
        exceptions = gui.label(EMPTY);
        panel.add(exceptions, "span 3, growx, wrap");

        JTable table = new JTable(model);
        gui.styleTable(table);
        table.setFont(monospace(table.getFont()));
        table.setShowHorizontalLines(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getAccessibleContext().setAccessibleName("8087 register stack");
        var columns = table.getColumnModel();
        columns.getColumn(0).setPreferredWidth(64);
        columns.getColumn(1).setPreferredWidth(table.getFontMetrics(table.getFont()).stringWidth("FFFF FFFFFFFFFFFFFFFF") + 32);
        columns.getColumn(2).setPreferredWidth(76);
        table.setPreferredScrollableViewportSize(new Dimension(table.getPreferredSize().width, 8 * table.getRowHeight()));
        for (int i = 0; i < 8; i++) model.setValueAt("ST(" + i + ")", i, 0);
        panel.add(gui.scrollPane(table), "span, growx, gaptop 8, wrap");

        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(close);
        panel.add(close, "span, align right, gaptop 8");
        refresh();
        return panel;
    }

    private JLabel addField(JPanel panel, String label, boolean text) {
        JLabel value = gui.label(EMPTY);
        if (!text) value.setFont(monospace(value.getFont()));
        panel.add(gui.label(label));
        panel.add(value);
        return value;
    }

    private static Font monospace(Font font) {
        return new Font(Font.MONOSPACED, font.getStyle(), font.getSize());
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible) {
            refresh();
            if (coprocessor.isInstalled()) refreshTimer.start();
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
        boolean installed = coprocessor.isInstalled();
        var snapshot = coprocessor.snapshot();
        state.setText(installed ? snapshot.busy() ? "Busy" : "Idle" : "Disabled");
        interrupt.setText(installed ? snapshot.interrupt ? "Asserted" : "Inactive" : EMPTY);
        control.setText(installed ? word(snapshot.control) : EMPTY);
        status.setText(installed ? word(snapshot.status) : EMPTY);
        tags.setText(installed ? word(snapshot.tags) : EMPTY);
        top.setText(installed ? Integer.toString(snapshot.top) : EMPTY);
        String exceptionText = installed ? exceptions(snapshot.status) : EMPTY;
        exceptions.setText(exceptionText);
        exceptions.setToolTipText(installed ? exceptionText : null);
        for (int i = 0; i < 8; i++) {
            int tag = snapshot.tag(i);
            ExtendedReal value = snapshot.register(i);
            setCell(i, 1, installed && tag != 3 ? String.format(Locale.ROOT, "%04X %016X", value.signExponent, value.significand) : EMPTY);
            setCell(i, 2, installed ? TAGS[tag] : EMPTY);
        }
    }

    private void setCell(int row, int column, String value) {
        if (!value.equals(model.getValueAt(row, column))) model.setValueAt(value, row, column);
    }

    private static String word(int value) {
        return String.format(Locale.ROOT, "%04Xh", value);
    }

    private static String exceptions(int status) {
        var names = new StringJoiner(", ");
        for (int bit = 0; bit < EXCEPTIONS.length; bit++) {
            if ((status & (1 << bit)) != 0) names.add(EXCEPTIONS[bit]);
        }
        return names.length() == 0 ? "None" : names.toString();
    }
}
