/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.emulib.application.MachineControl;

import javax.swing.*;
import java.awt.*;
import java.util.Objects;

/**
 * This is the dialog form that displays when the emuStudio automatization
 * is running.
 */
public class AutoDialog extends JDialog {
    private final JLabel lblAction = new JLabel("Initializing...");
    private final JButton btnStop = new JButton("Stop");

    public AutoDialog(MachineControl machineControl) {
        Objects.requireNonNull(machineControl);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setResizable(false);

        JLabel lblPerforming = new JLabel(
                "Running automatic emulation, please wait...",
                new ImageIcon(getClass().getResource("motherboard-icon.gif")), SwingConstants.LEADING
        );
        lblPerforming.setFont(lblPerforming.getFont().deriveFont(Font.BOLD));
        lblAction.setPreferredSize(new Dimension(338, lblAction.getPreferredSize().height));

        btnStop.addActionListener(e -> machineControl.stop());
        btnStop.setEnabled(false);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        buttons.add(btnStop);

        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(lblPerforming, BorderLayout.NORTH);
        content.add(lblAction, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        pack();
        setLocationRelativeTo(null);
    }

    /**
     * Sets abstract action. The abstract action is represented by a state
     * string and whether to enable the "Stop" button.
     *
     * @param action           action to show in the dialog
     * @param enableStopButton whether to enable the "Stop" button
     */
    public void setAction(String action, boolean enableStopButton) {
        lblAction.setText(action);
        btnStop.setEnabled(enableStopButton);
    }
}
