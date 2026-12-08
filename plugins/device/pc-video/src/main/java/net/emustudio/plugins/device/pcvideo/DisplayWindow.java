/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

final class DisplayWindow extends DialogBase {
    private static final Icon KEYBOARD_ICON = GUI.loadIcon("keyboard.png", DisplayWindow.class);

    private final GUI gui;
    private final XtKeyboardContext keyboard;
    private final Timer refresh;
    private final JPanel screen;
    private final XtKeyboardPanel keyboardPanel;

    DisplayWindow(JFrame parent, VideoContext video, XtKeyboardContext keyboard, GUI gui) {
        super(parent, video.isMonochrome() ? "IBM MDA display" : "IBM CGA display", false);
        this.gui = gui;
        this.keyboard = keyboard;
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        screen = new MonitorPanel(video);
        screen.getAccessibleContext().setAccessibleName(getTitle());
        screen.setFocusable(true);
        screen.setFocusTraversalKeysEnabled(false);
        keyboardPanel = keyboard == null ? null : new XtKeyboardPanel(gui, keyboard);
        if (keyboardPanel != null) {
            keyboardPanel.setVisible(false);
            addWindowFocusListener(new WindowAdapter() {
                @Override
                public void windowLostFocus(WindowEvent event) {
                    releaseKeys();
                }
            });
        }
        refresh = new Timer(33, event -> screen.repaint());
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        if (keyboardPanel == null) return screen;

        Action toggle = new AbstractAction("Show keyboard", KEYBOARD_ICON) {
            @Override
            public void actionPerformed(ActionEvent event) {
                boolean show = !keyboardPanel.isVisible();
                setKeyboardVisible(show);
                putValue(SHORT_DESCRIPTION, show ? "Hide keyboard" : "Show keyboard");
            }
        };
        toggle.putValue(Action.SHORT_DESCRIPTION, "Show keyboard");
        JToolBar toolbar = gui.toolBar();
        JButton button = gui.toolbarButton(toggle);
        button.setFocusable(false);
        toolbar.add(button);

        JPanel content = gui.panel("insets 0, gap 0, fill, hidemode 3", "[grow,fill]", "[grow,fill][pref!][pref!]");
        content.add(screen, "wrap");
        content.add(toolbar, "growx, wrap");
        content.add(keyboardPanel, "growx");
        GUI.addKeyListenerRecursively(content, new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent event) {
                keyboard.keyPressed(event);
            }

            @Override
            public void keyReleased(KeyEvent event) {
                keyboard.keyReleased(event);
            }
        });
        return content;
    }

    private void setKeyboardVisible(boolean visible) {
        int height = getContentPane().getPreferredSize().height;
        if (!visible) releaseKeys();
        keyboardPanel.setVisible(visible);
        int addedHeight = getContentPane().getPreferredSize().height - height;
        setSize(getWidth(), getHeight() + addedHeight);
        validate();
        screen.requestFocusInWindow();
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
        if (!visible && refresh != null) stopDisplay();
        super.setVisible(visible);
    }

    @Override
    public void dispose() {
        stopDisplay();
        super.dispose();
    }

    private void stopDisplay() {
        refresh.stop();
        if (keyboard != null) releaseKeys();
    }

    private void releaseKeys() {
        keyboard.releaseKeys();
        keyboardPanel.clearModifiers();
    }
}
