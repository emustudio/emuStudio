/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import javax.swing.*;
import java.awt.event.FocusListener;
import java.awt.event.KeyListener;

final class DisplayWindow extends DialogBase {
    private final Timer refresh;
    private final JPanel screen;

    DisplayWindow(JFrame parent, VideoContext video, KeyListener keyboard, FocusListener keyboardFocus) {
        super(parent, video.isMonochrome() ? "IBM MDA display" : "IBM CGA display", false);
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        screen = new MonitorPanel(video);
        screen.getAccessibleContext().setAccessibleName(getTitle());
        screen.setFocusable(true);
        screen.setFocusTraversalKeysEnabled(false);
        if (keyboard != null) screen.addKeyListener(keyboard);
        if (keyboardFocus != null) screen.addFocusListener(keyboardFocus);
        screen.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                screen.requestFocusInWindow();
            }
        });
        refresh = new Timer(33, event -> screen.repaint());
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        return screen;
    }

    @Override
    protected boolean shouldCloseOnEscape() {
        return false;
    }

    void open() {
        setVisible(true);
        screen.requestFocusInWindow();
        refresh.start();
    }

    @Override
    public void setVisible(boolean visible) {
        if (!visible && refresh != null) refresh.stop();
        super.setVisible(visible);
    }

    @Override
    public void dispose() {
        refresh.stop();
        super.dispose();
    }
}
