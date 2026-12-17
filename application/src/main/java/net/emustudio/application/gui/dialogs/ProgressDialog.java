/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.util.Objects;

import static net.emustudio.application.gui.framework.EmuStudioGui.loadIcon;

/**
 * Modeless dialog shown while a virtual computer loads or automatic emulation runs.
 */
public class ProgressDialog extends DialogBase {
    private final GUI gui;
    private final String heading;
    private final Runnable cancel;

    private final JLabel lblAction;
    private final JButton btnStop = new JButton("Stop");

    private ProgressDialog(GUI gui, String title, String heading, String status, Runnable cancel) {
        super((JFrame) null, title, false);
        this.gui = gui;
        this.heading = heading;
        this.cancel = cancel;
        this.lblAction = gui.label(status);
        setResizable(false);
        if (cancel != null) {
            setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        }
        buildContent();
    }

    public static ProgressDialog loading(GUI gui) {
        return new ProgressDialog(gui, "emuStudio", "Loading computer, please wait...",
                "If you see some errors, please see the log file.", null);
    }

    /**
     * @param cancel called when the user presses "Stop"
     */
    public static ProgressDialog automation(Runnable cancel, GUI gui) {
        return new ProgressDialog(gui, "Automatic Emulation", "Running automatic emulation, please wait...",
                "Initializing...", Objects.requireNonNull(cancel));
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, filly", "[]", "[grow]");

        JLabel lblHeading = gui.labelBold(heading);
        lblHeading.setIcon(loadIcon("/net/emustudio/application/gui/icons/motherboard.png"));
        panel.add(lblHeading, "wrap, gapbottom 10");

        if (cancel == null) {
            panel.add(lblAction, "wrap");
            return panel;
        }

        btnStop.addActionListener(e -> {
            setAction("Stopping emulation...", false);
            cancel.run();
        });
        btnStop.setEnabled(false);

        panel.add(lblAction, "growx, wrap, gapbottom 10");
        panel.add(btnStop, "align right");
        return panel;
    }

    /**
     * Shows the current automation step and whether the "Stop" button is enabled.
     *
     * @param action           action to show in the dialog
     * @param enableStopButton whether to enable the "Stop" button
     */
    public void setAction(String action, boolean enableStopButton) {
        lblAction.setText(action);
        lblAction.repaint();
        btnStop.setEnabled(enableStopButton);
    }
}
