/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import javax.swing.*;
import java.awt.*;

public class LoadingDialog extends JDialog {

    public LoadingDialog() {
        setTitle("emuStudio");
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        setResizable(false);

        JLabel lblLoading = new JLabel(
                "Loading computer, please wait...", new ImageIcon(getClass().getResource("loading.gif")),
                SwingConstants.LEADING
        );
        lblLoading.setFont(lblLoading.getFont().deriveFont(Font.BOLD));

        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 24, 12));
        content.add(lblLoading, BorderLayout.NORTH);
        content.add(new JLabel("If you see some errors, please see the log file."), BorderLayout.CENTER);
        setContentPane(content);
        pack();
        setLocationRelativeTo(null);
    }
}
