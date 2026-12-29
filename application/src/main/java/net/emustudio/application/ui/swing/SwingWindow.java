/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import com.formdev.flatlaf.util.UIScale;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Swing window with the content of a window widget, or of more widgets which are docked next to each other.
 * <p>
 * Docked widgets share one window, instead of having windows which follow each other, because some window managers do not
 * let an application move its windows.
 */
final class SwingWindow {
    private static final String CLOSE = "emustudio.close";
    private static final int TITLE_BUTTONS_WIDTH = 100;
    private static final int SETTLING_MILLIS = 500;

    private final boolean modal;
    private final Window window;
    private final JRootPane rootPane;
    private final List<DockPane> panes = new ArrayList<>();
    private final Body body = new Body();
    private final Timer settling = new Timer(SETTLING_MILLIS, e -> requestedSize = null);
    private Dimension requestedSize; // size of the body from the last resizing; null if the window has settled
    private DockPane active;
    private boolean undocked;
    private boolean headers;
    private boolean headersAfterClosing;
    private boolean closing;
    private boolean closed;

    SwingWindow(DockPane pane, Window owner) {
        this.modal = pane.getWidget().isModal();
        settling.setRepeats(false);
        if (owner == null && !modal) {
            JFrame frame = new JFrame();
            frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            this.window = frame;
            this.rootPane = frame.getRootPane();
        } else {
            JDialog dialog = new JDialog(owner, modal
                    ? Dialog.ModalityType.APPLICATION_MODAL : Dialog.ModalityType.MODELESS);
            dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            this.window = dialog;
            this.rootPane = dialog.getRootPane();
        }
        window.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                userClose();
            }
        });
        window.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowGainedFocus(WindowEvent e) {
                active.getWidget().userFocusGained();
            }

            @Override
            public void windowLostFocus(WindowEvent e) {
                if (!closed) {
                    active.getWidget().userFocusLost();
                }
            }
        });
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), CLOSE);
        rootPane.getActionMap().put(CLOSE, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                active.getWidget().userClose();
            }
        });
        insert(pane, 1);
    }

    boolean isModal() {
        return modal;
    }

    Window getWindow() {
        return window;
    }

    /**
     * @return panes from left to right
     */
    List<DockPane> getPanes() {
        return List.copyOf(panes);
    }

    /**
     * @return pane which gets the keys
     */
    DockPane getActive() {
        return active;
    }

    /**
     * Tells whether the user undocked the content from another window, so new windows do not dock here.
     *
     * @return true if the user wants it alone
     */
    boolean isUndocked() {
        return undocked;
    }

    void setUndocked(boolean undocked) {
        this.undocked = undocked;
    }

    /**
     * Shows the window. If it is modal, it returns after the window is closed.
     *
     * @param bounds place and size from the last time, without headers; null for the first time
     */
    void open(Rectangle bounds) {
        rootPane.setContentPane(modal ? new GrowingPane(body) : body);
        window.pack();
        if (bounds != null) {
            window.setBounds(bounds.x, bounds.y, bounds.width, bounds.height + headerHeight());
        } else {
            window.setSize(Math.max(window.getWidth(), titleWidth()), window.getHeight());
            window.setLocationRelativeTo(window.getOwner());
        }
        window.setVisible(true);
    }

    /**
     * Estimates the width which shows the whole title. The window manager draws the title in a font which Java does not
     * know, so this counts with a monospaced one, which is wider than most of the others.
     */
    private int titleWidth() {
        String title = (window instanceof Dialog) ? ((Dialog) window).getTitle() : ((Frame) window).getTitle();
        Font font = new Font(Font.MONOSPACED, Font.BOLD, UIManager.getFont("Label.font").getSize());
        int width = rootPane.getFontMetrics(font).stringWidth(title) + UIScale.scale(TITLE_BUTTONS_WIDTH);
        return Math.min(width, GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width);
    }

    /**
     * Adds a pane to the end of the open window, which grows by its width.
     *
     * @param pane   new pane
     * @param bounds place and size of the window which the pane had, see {@link #getBounds(DockPane)}; can be null
     */
    void dock(DockPane pane, Rectangle bounds) {
        keepWidths();
        Insets insets = window.getInsets();
        int width = (bounds == null)
                ? pane.getPreferredSize().width : Math.max(1, bounds.width - insets.left - insets.right);
        pane.updateHeader(headers, true);
        insert(pane, width);
        resize(width + Body.GAP, Math.max(0, pane.getPreferredSize().height - bodySize().height));
    }

    /**
     * Removes a pane. The window shrinks by its width; the last pane closes the window.
     */
    void remove(DockPane pane) {
        keepWidths();
        int index = panes.indexOf(pane);
        int width = widthOf(pane);
        panes.remove(pane);
        if (panes.isEmpty()) {
            closed = true;
            window.dispose();
        }
        body.remove(pane);
        pane.setHost(null);
        if (panes.isEmpty()) {
            return;
        }
        if (active == pane) {
            active = panes.get(Math.min(index, panes.size() - 1));
            updateDefaultButton();
            active.focusContent();
        }
        updateTitle();
        updateAlwaysOnTop();
        if (!closing) {
            resize(-width - Body.GAP, 0);
        }
    }

    /**
     * Changes the size of the open window, so the other content keeps its size.
     *
     * @param width  added width; negative to make the window narrower
     * @param height added height; negative to make the window lower
     * @return how much the size really changed; the window cannot be larger than the screen
     */
    Dimension addSize(int width, int height) {
        Dimension before = bodySize();
        resize(width, height);
        Dimension after = bodySize();
        return new Dimension(after.width - before.width, after.height - before.height);
    }

    /**
     * Changes the size of the open window, so a pane has its preferred size. Other panes keep their widths, and they do not
     * get lower.
     *
     * @param pane pane in this window
     */
    void fit(DockPane pane) {
        keepWidths();
        Dimension preferred = pane.getPreferredSize();
        int width = preferred.width - widthOf(pane);
        int height = preferred.height - bodySize().height;
        body.setShare(pane, preferred.width);
        resize(width, (panes.size() > 1) ? Math.max(0, height) : height);
    }

    private void insert(DockPane pane, int width) {
        panes.add(pane);
        body.setShare(pane, width);
        body.add(pane);
        pane.setHost(this);
        if (active == null) {
            active = pane;
            updateDefaultButton();
        }
        updateTitle();
        updateAlwaysOnTop();
    }

    /**
     * Returns the place and size which the window would have if it had only the given pane, without a header.
     *
     * @param pane pane in this window
     * @return bounds on the screen
     */
    Rectangle getBounds(DockPane pane) {
        Rectangle bounds = window.getBounds();
        Dimension borders = bordersSize();
        bounds.width = widthOf(pane) + borders.width;
        bounds.x += pane.getX();
        bounds.height = bodySize().height - headerHeight() + borders.height;
        return bounds;
    }

    /**
     * Shows or hides headers of all panes. The window grows or shrinks, so the size of the content stays.
     *
     * @param visible true if there is another window in the same group
     */
    void updateHeaders(boolean visible) {
        if (closing) {
            headersAfterClosing = visible;
            return;
        }
        int before = headerHeight();
        headers = visible;
        for (DockPane pane : panes) {
            pane.updateHeader(visible, panes.size() > 1);
        }
        int after = headerHeight();
        if (before != after) {
            resize(0, after - before);
        }
    }

    private int headerHeight() {
        return headers ? active.getHeaderHeight() : 0;
    }

    /**
     * The focus moved to a component of this window.
     */
    void focusMoved(Component component) {
        DockPane pane = DockPane.of(component);
        if (pane != null && pane.getHost() == this) {
            pane.setLastFocus(component);
            activate(pane);
        }
    }

    /**
     * Gives keys of the window to the pane.
     */
    void activate(DockPane pane) {
        if (active != pane) {
            DockPane old = active;
            active = pane;
            updateDefaultButton();
            body.repaint();
            old.getWidget().userFocusLost();
            if (window.isFocused()) {
                pane.getWidget().userFocusGained();
            }
        }
    }

    void updateDefaultButton() {
        if (rootPane.getDefaultButton() != active.getDefaultButton()) {
            rootPane.setDefaultButton(active.getDefaultButton());
        }
    }

    void updateTitle() {
        String title = panes.stream().map(pane -> pane.getWidget().getTitle()).collect(Collectors.joining(", "));
        if (window instanceof Dialog && !title.equals(((Dialog) window).getTitle())) {
            ((Dialog) window).setTitle(title);
        } else if (window instanceof Frame && !title.equals(((Frame) window).getTitle())) {
            ((Frame) window).setTitle(title);
        }
    }

    /**
     * The window is always on top if the user wants it for any of its panes.
     */
    void updateAlwaysOnTop() {
        window.setAlwaysOnTop(panes.stream().anyMatch(DockPane::isAlwaysOnTop));
    }

    /**
     * Brings the open window to the front.
     *
     * @param pane pane which gets the focus
     */
    void toFront(DockPane pane) {
        if (window instanceof Frame) {
            Frame frame = (Frame) window;
            frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
        }
        window.toFront();
        window.requestFocus();
        if (panes.size() > 1) {
            activate(pane);
            pane.focusContent();
        }
    }

    private void userClose() {
        layOutToBodySize();
        closing = true; // the layout stays, so each pane remembers its own size
        headersAfterClosing = headers;
        try {
            getPanes().forEach(pane -> pane.getWidget().userClose());
        } finally {
            closing = false;
        }
        if (!closed) {
            updateHeaders(headersAfterClosing); // some panes cannot be closed by the user
            body.revalidate();
        }
    }

    /**
     * Remembers the current widths, so a new or removed pane does not change the others.
     */
    private void keepWidths() {
        int[] widths = panes.stream().mapToInt(this::widthOf).toArray();
        for (int i = 0; i < widths.length; i++) {
            if (widths[i] > 0) {
                body.setShare(panes.get(i), widths[i]);
            }
        }
    }

    /**
     * Returns the size which the body has, or will have. For a while after the window changes its size, some window
     * managers still report the old one, so another change must not start from it.
     */
    private Dimension bodySize() {
        if (requestedSize != null) {
            return requestedSize;
        }
        Dimension borders = bordersSize();
        return new Dimension(window.getWidth() - borders.width, window.getHeight() - borders.height);
    }

    /**
     * Returns the width which a pane has, or will have, see {@link #bodySize()}.
     */
    int widthOf(DockPane pane) {
        layOutToBodySize();
        return pane.getWidth();
    }

    private void layOutToBodySize() {
        if (requestedSize != null && !closing) {
            body.setSize(requestedSize);
            body.doLayout();
        }
    }

    private Dimension bordersSize() {
        Insets insets = window.getInsets();
        return new Dimension(insets.left + insets.right, insets.top + insets.bottom);
    }

    /**
     * Changes the size of the open window. It stays on the screen if it was there.
     */
    private void resize(int width, int height) {
        body.revalidate();
        body.repaint();
        boolean maximized = window instanceof Frame
                && (((Frame) window).getExtendedState() & Frame.MAXIMIZED_BOTH) != 0;
        if (!window.isShowing() || maximized) {
            return;
        }
        GraphicsConfiguration configuration = window.getGraphicsConfiguration();
        Rectangle screen = configuration.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
        int right = screen.x + screen.width - insets.right;
        int bottom = screen.y + screen.height - insets.bottom;

        Dimension borders = bordersSize();
        Dimension size = bodySize();
        Rectangle bounds = window.getBounds();
        bounds.setSize(size.width + borders.width, size.height + borders.height);
        if (width != 0) {
            int most = right - screen.x - insets.left;
            bounds.width = Math.min(bounds.width + width, Math.max(bounds.width, most));
            if (width > 0 && bounds.x + bounds.width > right) {
                bounds.x = Math.max(screen.x + insets.left, right - bounds.width);
            }
        }
        if (height != 0) {
            int most = bottom - screen.y - insets.top;
            bounds.height = Math.min(bounds.height + height, Math.max(bounds.height, most));
            if (height > 0 && bounds.y + bounds.height > bottom) {
                bounds.y = Math.max(screen.y + insets.top, bottom - bounds.height);
            }
        }
        requestedSize = new Dimension(bounds.width - borders.width, bounds.height - borders.height);
        settling.restart();
        if (bounds.getLocation().equals(window.getLocation())) {
            window.setSize(bounds.getSize()); // with setBounds, some window managers move it by the height of its title bar
        } else {
            window.setBounds(bounds);
        }
        window.validate();
    }

    /**
     * Panes next to each other. Each of them has a share of the width, so all of them follow the size of the window.
     */
    private static final class Body extends JPanel {
        private static final int GAP = 1;
        private static final String SHARE = "emustudio.share";

        private Body() {
            super(null);
            setLayout(new Columns());
        }

        private void setShare(DockPane pane, int width) {
            pane.putClientProperty(SHARE, width);
        }

        private static int share(Component pane) {
            return (Integer) ((JComponent) pane).getClientProperty(SHARE);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(UIManager.getColor("Component.borderColor")); // seen in gaps only
            g.fillRect(0, 0, getWidth(), getHeight());
        }

        private static final class Columns implements LayoutManager {

            @Override
            public void layoutContainer(Container parent) {
                long total = 0;
                for (Component pane : parent.getComponents()) {
                    total += share(pane);
                }
                int count = parent.getComponentCount();
                int width = Math.max(0, parent.getWidth() - (count - 1) * GAP);
                long before = 0;
                for (int i = 0; i < count; i++) {
                    Component pane = parent.getComponent(i);
                    int start = (int) (width * before / total);
                    before += share(pane);
                    int end = (int) (width * before / total);
                    pane.setBounds(start + i * GAP, 0, end - start, parent.getHeight());
                }
            }

            @Override
            public Dimension preferredLayoutSize(Container parent) {
                return size(parent, true);
            }

            @Override
            public Dimension minimumLayoutSize(Container parent) {
                return size(parent, false);
            }

            private static Dimension size(Container parent, boolean preferred) {
                Dimension size = new Dimension((parent.getComponentCount() - 1) * GAP, 0);
                for (Component pane : parent.getComponents()) {
                    Dimension child = preferred ? pane.getPreferredSize() : pane.getMinimumSize();
                    size.width += child.width;
                    size.height = Math.max(size.height, child.height);
                }
                return size;
            }

            @Override
            public void addLayoutComponent(String name, Component component) {
            }

            @Override
            public void removeLayoutComponent(Component component) {
            }
        }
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
            requestedSize = null;
            window.setSize(
                    Math.max(window.getWidth(), Math.min(window.getWidth() + width, screen.width)),
                    Math.max(window.getHeight(), Math.min(window.getHeight() + height, screen.height))
            );
            window.validate();
        }
    }
}
