/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.formdev.flatlaf.icons.FlatAbstractIcon;

import javax.swing.*;
import java.awt.*;

/**
 * A column with a title, which can be collapsed to one button.
 */
final class Sidebar extends JPanel {
    /**
     * Property which changes when the sidebar is expanded or collapsed.
     */
    static final String EXPANDED = "expanded";

    private static final Icon COLLAPSE = icon(false);
    private static final Icon EXPAND = icon(true);

    private final String name;
    private final JLabel title;
    private final JComponent content;
    private final JButton toggle = new JButton();
    private final JPanel header = new JPanel(new BorderLayout(6, 0));

    Sidebar(String name, JLabel title, JComponent content) {
        super(new BorderLayout());
        this.name = name;
        this.title = title;
        this.content = content;

        toggle.putClientProperty("JButton.buttonType", "toolBarButton");
        toggle.addActionListener(e -> setExpanded(!isExpanded()));
        header.setBorder(BorderFactory.createEmptyBorder(7, 10, 7, 8));
        header.add(title, BorderLayout.CENTER);
        header.add(toggle, BorderLayout.LINE_END);
        add(header, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);
        setExpanded(true);
    }

    boolean isExpanded() {
        return content.isVisible();
    }

    void setExpanded(boolean expanded) {
        boolean before = isExpanded();
        content.setVisible(expanded);
        title.setVisible(expanded);
        toggle.setIcon(expanded ? COLLAPSE : EXPAND);
        String action = (expanded ? "Collapse " : "Expand ") + name;
        toggle.setToolTipText(action);
        toggle.getAccessibleContext().setAccessibleName(action);
        revalidate();
        repaint();
        firePropertyChange(EXPANDED, before, expanded);
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension preferred = super.getPreferredSize();
        if (isExpanded()) {
            // a long title does not make the column wider
            Insets insets = getInsets();
            preferred.width = content.getPreferredSize().width + insets.left + insets.right;
        }
        return preferred;
    }

    @Override
    public Dimension getMinimumSize() {
        Dimension minimum = super.getMinimumSize();
        Insets insets = getInsets();
        Insets padding = header.getInsets();
        minimum.width = toggle.getPreferredSize().width + padding.left + padding.right + insets.left + insets.right;
        return minimum;
    }

    private static Icon icon(boolean expand) {
        return new FlatAbstractIcon(12, 12, null) {
            @Override
            protected void paintIcon(Component component, Graphics2D graphics) {
                graphics.setColor(component.getForeground());
                graphics.fillRect(1, 5, 10, 2);
                if (expand) {
                    graphics.fillRect(5, 1, 2, 10);
                }
            }
        };
    }
}
