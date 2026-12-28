/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.WindowWidget;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * Swing window of a window widget. A new one is created each time the window is shown.
 */
final class SwingWindow {
    private static final String CLOSE = "emustudio.close";
    private static final int BORDER = 10;

    private final WindowWidget widget;
    private final Window window;
    private final JRootPane rootPane;
    private final ContainerView content;
    private boolean closed;

    SwingWindow(WindowWidget widget, Window owner, FrameScheduler scheduler) {
        this.widget = widget;
        if (owner == null && !widget.isModal()) {
            JFrame frame = new JFrame();
            frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            this.window = frame;
            this.rootPane = frame.getRootPane();
        } else {
            JDialog dialog = new JDialog(owner, widget.isModal()
                    ? Dialog.ModalityType.APPLICATION_MODAL : Dialog.ModalityType.MODELESS);
            dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            this.window = dialog;
            this.rootPane = dialog.getRootPane();
        }
        this.content = new ContainerView(widget, scheduler) {
            @Override
            void update() {
                super.update();
                String title = SwingWindow.this.widget.getTitle();
                if (window instanceof Dialog && !title.equals(((Dialog) window).getTitle())) {
                    ((Dialog) window).setTitle(title);
                } else if (window instanceof Frame && !title.equals(((Frame) window).getTitle())) {
                    ((Frame) window).setTitle(title);
                }
            }
        };
        window.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                widget.userClose();
            }
        });
        window.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(WindowEvent e) {
                if (!closed) {
                    widget.userFocusLost();
                }
            }
        });
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), CLOSE);
        rootPane.getActionMap().put(CLOSE, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                widget.userClose();
            }
        });
    }

    WindowWidget getWidget() {
        return widget;
    }

    Window getWindow() {
        return window;
    }

    /**
     * Shows the window. If it is modal, it returns after the window is closed.
     *
     * @param bounds place and size from the last time; null for the first time
     */
    void open(Rectangle bounds) {
        content.start(null);
        JComponent pane = content.component();
        pane.setBorder(BorderFactory.createEmptyBorder(BORDER, BORDER, BORDER, BORDER));
        pane.setOpaque(true);
        rootPane.setContentPane(pane);
        window.pack();
        if (bounds != null) {
            window.setBounds(bounds);
        } else {
            window.setLocationRelativeTo(window.getOwner());
        }
        window.setVisible(true);
    }

    /**
     * Brings the open window to the front.
     */
    void toFront() {
        if (window instanceof Frame) {
            Frame frame = (Frame) window;
            frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
        }
        window.toFront();
        window.requestFocus();
    }

    /**
     * Hides the window and disconnects its views.
     *
     * @return place and size of the window
     */
    Rectangle close() {
        Rectangle bounds = window.getBounds();
        closed = true;
        window.dispose();
        content.dispose();
        widget.userFocusLost();
        return bounds;
    }
}
