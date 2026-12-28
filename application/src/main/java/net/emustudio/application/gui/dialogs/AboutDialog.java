/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;

import static net.emustudio.application.Resources.getCopyright;
import static net.emustudio.application.Resources.getVersion;

public class AboutDialog extends JDialog {
    private static final String LICENSE = "This program comes with ABSOLUTELY NO WARRANTY. This is free software, and "
            + "you are welcome to redistribute it under certain conditions; for details see<br/>"
            + "https://www.gnu.org/licenses/gpl-3.0.html<br/><br/>"
            + "For more information about emuStudio, see<br/>https://www.emustudio.net/";

    public AboutDialog(JFrame parent) {
        super(parent, "About emuStudio", true);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        getRootPane().registerKeyboardAction(
                e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        JLabel lblLogo = new JLabel(new ImageIcon(getClass().getResource("logo.png")));
        lblLogo.setBackground(Color.WHITE);
        lblLogo.setOpaque(true);
        lblLogo.setBorder(BorderFactory.createLineBorder(Color.BLACK));
        JLabel lblInfo = new JLabel("<html><body style='width: 300px'><b>emuStudio</b><br/><br/>" + getCopyright()
                + "<br/><br/>Version <b>" + getVersion() + "</b><br/><br/>" + LICENSE + "</body></html>");
        lblInfo.setVerticalAlignment(SwingConstants.TOP);

        JPanel content = new JPanel(new BorderLayout(18, 0));
        content.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        content.add(lblLogo, BorderLayout.WEST);
        content.add(lblInfo, BorderLayout.CENTER);
        setContentPane(content);
        pack();
        setLocationRelativeTo(parent);
    }
}
