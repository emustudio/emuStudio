/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import javax.swing.text.DefaultCaret;
import java.awt.Font;
import java.util.function.Supplier;

/** Live, non-modal view of a disk drive or controller. */
public final class DiskStatusDialog extends DialogBase {
    private final GUI gui;
    private final JTextArea text;
    private final Timer refresh;

    /**
     * Create a status window. The snapshot function must not acknowledge or modify guest registers.
     * @param parent application window
     * @param title name of the drive or controller
     * @param gui emuStudio component factory
     * @param snapshot supplies a read-only status snapshot
     */
    public DiskStatusDialog(JFrame parent, String title, GUI gui, Supplier<String> snapshot) {
        super(parent, title, false);
        this.gui = gui;
        text = gui.textAreaReadOnly(11, 48);
        text.setText(snapshot.get());
        text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, text.getFont().getSize()));
        text.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        ((DefaultCaret) text.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        refresh = new Timer(150, event -> {
            String next = snapshot.get();
            if (!next.equals(text.getText())) text.setText(next);
        });
        buildContent();
    }

    @Override protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fill, wrap", "[grow]", "[grow,fill][]");
        panel.add(gui.scrollPane(text), "grow");
        JButton close = gui.button("Close");
        close.addActionListener(event -> dispose());
        panel.add(close, "align right");
        return panel;
    }

    @Override public void setVisible(boolean visible) {
        if (refresh != null) {
            if (visible) refresh.start();
            else refresh.stop();
        }
        super.setVisible(visible);
    }

    @Override public void dispose() {
        refresh.stop();
        super.dispose();
    }
}
