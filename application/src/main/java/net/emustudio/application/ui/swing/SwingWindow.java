/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ComponentWidget;
import net.emustudio.application.ui.PanelWidget;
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
     * @return true if the only content is a Swing component or a panel with its own colors, which have their own margins
     */
    private boolean isFilledByContent() {
        if (widget.getChildren().size() != 1) {
            return false;
        }
        AbstractWidget<?> child = widget.getChildren().get(0);
        return child instanceof ComponentWidget
                || (child instanceof PanelWidget && ((PanelWidget) child).getColors() != null);
    }

    /**
     * Shows the window. If it is modal, it returns after the window is closed.
     *
     * @param bounds place and size from the last time; null for the first time
     */
    void open(Rectangle bounds) {
        content.start(null);
        JComponent pane = content.component();
        if (!isFilledByContent()) {
            pane.setBorder(BorderFactory.createEmptyBorder(BORDER, BORDER, BORDER, BORDER));
        }
        pane.setOpaque(true);
        rootPane.setContentPane(widget.isModal() ? new GrowingPane(pane) : pane);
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

    /**
     * Content of a dialog. When it starts to need more room, e.g. to show an error, the dialog grows; it never shrinks, and
     * a size chosen by the user stays if the content is the same.
     */
    private final class GrowingPane extends JPanel {
        private Dimension needed;

        private GrowingPane(JComponent content) {
            super(new BorderLayout());
            add(content);
        }

        @Override
        public void doLayout() {
            super.doLayout();
            Dimension before = needed;
            needed = getPreferredSize();
            if (before != null && (needed.width > before.width || needed.height > before.height)) {
                SwingUtilities.invokeLater(this::grow);
            }
        }

        private void grow() {
            Dimension preferred = getPreferredSize();
            int width = Math.max(0, preferred.width - getWidth());
            int height = Math.max(0, preferred.height - getHeight());
            if (closed || (width == 0 && height == 0)) {
                return;
            }
            Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            window.setSize(
                    Math.max(window.getWidth(), Math.min(window.getWidth() + width, screen.width)),
                    Math.max(window.getHeight(), Math.min(window.getHeight() + height, screen.height))
            );
            window.validate();
        }
    }
}
