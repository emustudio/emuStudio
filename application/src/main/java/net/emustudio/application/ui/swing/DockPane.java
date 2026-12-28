/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ComponentWidget;
import net.emustudio.application.ui.PanelWidget;
import net.emustudio.application.ui.WindowWidget;

import javax.swing.*;
import java.awt.*;
import java.util.function.Consumer;

/**
 * Content of a window widget. It is in a {@link SwingWindow}, alone or next to other docked panes, and it can move to
 * another one.
 * <p>
 * If there is something to dock to, the pane has a header with a button which docks or undocks it.
 */
final class DockPane extends JPanel {
    private static final int BORDER = 10;

    private final WindowWidget widget;
    private final ContainerView content;
    private final Header header;
    private SwingWindow host;
    private Component lastFocus;
    private JButton defaultButton;

    /**
     * @param widget     window widget
     * @param scheduler  scheduler of changes
     * @param toggleDock called when the user wants to dock or undock the pane
     */
    DockPane(WindowWidget widget, FrameScheduler scheduler, Consumer<DockPane> toggleDock) {
        super(new BorderLayout());
        this.widget = widget;
        this.header = new Header(() -> toggleDock.accept(this));
        this.content = new ContainerView(widget, scheduler) {
            @Override
            void update() {
                super.update();
                header.title.setText(Parts.text(DockPane.this.widget.getTitle()));
                if (host != null) {
                    host.updateTitle();
                }
            }
        };
    }

    /**
     * Returns the pane around a component.
     *
     * @param component component; can be null
     * @return pane; null if the component is not in any
     */
    static DockPane of(Component component) {
        return (component instanceof DockPane)
                ? (DockPane) component : (DockPane) SwingUtilities.getAncestorOfClass(DockPane.class, component);
    }

    /**
     * Creates the components.
     */
    void start() {
        content.start(null);
        JComponent component = content.component();
        if (!isFilledByContent()) {
            component.setBorder(BorderFactory.createEmptyBorder(BORDER, BORDER, BORDER, BORDER));
        }
        component.setOpaque(true);
        add(component);
    }

    /**
     * Disconnects the views.
     */
    void dispose() {
        content.dispose();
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

    WindowWidget getWidget() {
        return widget;
    }

    /**
     * @return window with this pane; null if it is not in any
     */
    SwingWindow getHost() {
        return host;
    }

    void setHost(SwingWindow host) {
        this.host = host;
    }

    /**
     * Tells whether the pane gets the keys of its window.
     *
     * @return true if it does; it is always true if the pane is alone in the window
     */
    boolean isActive() {
        return host == null || host.getActive() == this;
    }

    JButton getDefaultButton() {
        return defaultButton;
    }

    void setDefaultButton(JButton button) {
        defaultButton = button;
        if (host != null) {
            host.updateDefaultButton();
        }
    }

    void setLastFocus(Component component) {
        lastFocus = component;
    }

    /**
     * Moves the focus to the component which had it the last time, or to the first one.
     */
    void focusContent() {
        Component target = lastFocus;
        if (target == null || !target.isShowing() || !SwingUtilities.isDescendingFrom(target, this)) {
            target = host.getWindow().getFocusTraversalPolicy().getFirstComponent(content.component());
        }
        ((target != null) ? target : this).requestFocusInWindow();
    }

    /**
     * Shows or hides the header.
     *
     * @param visible true if there is something to dock to
     * @param docked  true if other panes are in the same window
     */
    void updateHeader(boolean visible, boolean docked) {
        if (!visible) {
            remove(header);
        } else if (header.getParent() == null) {
            SwingUtilities.updateComponentTreeUI(header); // it could miss a change of the theme
            add(header, BorderLayout.PAGE_START);
        }
        header.dock.setSelected(docked);
        String action = docked ? "Undock the window" : "Dock to the other windows";
        header.dock.setToolTipText(action);
        header.dock.getAccessibleContext().setAccessibleName(action);
        header.close.setVisible(docked);
    }

    /**
     * @return height of the header, also when it is not shown
     */
    int getHeaderHeight() {
        return header.getPreferredSize().height;
    }

    private final class Header extends JPanel {
        private static final int LINE = 2;

        // Colors are read when they are painted, so they follow a change of the theme
        private final JLabel title = new JLabel() {
            @Override
            public Color getForeground() {
                return UIManager.getColor(isActive() ? "Label.foreground" : "Label.disabledForeground");
            }
        };
        private final JToggleButton dock = new JToggleButton(SwingIcons.load(GuiUtils.icon("dock.svg")));
        private final JButton close = new JButton(SwingIcons.load(GuiUtils.icon("close.svg")));

        private Header(Runnable toggleDock) {
            super(new BorderLayout());
            setBorder(BorderFactory.createEmptyBorder(2, BORDER, 2 + LINE, 4));
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
            buttons.setOpaque(false);
            for (AbstractButton button : new AbstractButton[]{dock, close}) {
                button.putClientProperty("JButton.buttonType", "toolBarButton");
                button.setFocusable(false);
                buttons.add(button);
            }
            dock.addActionListener(e -> toggleDock.run());
            close.addActionListener(e -> widget.userClose());
            close.setToolTipText("Close");
            close.getAccessibleContext().setAccessibleName("Close");
            add(title);
            add(buttons, BorderLayout.LINE_END);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int line = isActive() ? LINE : 1;
            g.setColor(UIManager.getColor(isActive() ? "TabbedPane.underlineColor" : "Component.borderColor"));
            g.fillRect(0, getHeight() - line, getWidth(), line);
        }
    }
}
