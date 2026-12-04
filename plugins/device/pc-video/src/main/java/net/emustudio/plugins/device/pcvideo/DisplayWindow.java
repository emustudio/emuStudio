/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.KeyListener;

final class DisplayWindow extends DialogBase {
    private final Timer refresh;
    private final JPanel screen;
    private final JLabel keyboardStatus;

    DisplayWindow(JFrame parent, GUI gui, VideoContext video, KeyListener keyboard, FocusListener keyboardFocus) {
        super(parent, video.isMonochrome() ? "IBM MDA display" : "IBM CGA display", false);
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        screen = new MonitorPanel(video);
        screen.getAccessibleContext().setAccessibleName(getTitle());
        keyboardStatus = keyboard == null ? null : gui.label("Click the display to send keys to the PC.");
        screen.setFocusable(true);
        screen.setFocusTraversalKeysEnabled(false);
        if (keyboard != null) {
            screen.addKeyListener(keyboard);
            screen.addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent event) {
                    keyboardStatus.setText("Keyboard input goes to the PC.");
                }

                @Override public void focusLost(FocusEvent event) {
                    keyboardStatus.setText("Click the display to send keys to the PC.");
                }
            });
        }
        if (keyboardFocus != null) screen.addFocusListener(keyboardFocus);
        screen.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent e) { screen.requestFocusInWindow(); }
        });
        refresh = new Timer(33, event -> screen.repaint());
        buildContent();
    }

    @Override protected JComponent initializeComponents() {
        if (keyboardStatus == null) return screen;
        JPanel content = new JPanel(new BorderLayout());
        content.add(screen, BorderLayout.CENTER);
        keyboardStatus.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        content.add(keyboardStatus, BorderLayout.SOUTH);
        return content;
    }

    @Override protected boolean shouldCloseOnEscape() { return false; }

    void open() {
        setVisible(true);
        screen.requestFocusInWindow();
        refresh.start();
    }

    @Override public void setVisible(boolean visible) {
        if (!visible && refresh != null) refresh.stop();
        super.setVisible(visible);
    }

    @Override public void dispose() {
        refresh.stop();
        super.dispose();
    }
}
