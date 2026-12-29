/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.TabsWidget;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

final class TabsView extends SwingView<TabsWidget> {
    private final JTabbedPane tabs = new JTabbedPane();
    private final List<ContainerView> pages = new ArrayList<>();

    TabsView(TabsWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        tabs.addChangeListener(e -> {
            if (!isUpdating()) {
                widget.userSelected(tabs.getSelectedIndex());
            }
        });
    }

    @Override
    JComponent component() {
        return tabs;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    @Override
    void update() {
        List<TabsWidget.Tab> current = widget.getTabs();
        for (int i = pages.size(); i < current.size(); i++) {
            TabsWidget.Tab tab = current.get(i);
            ContainerView page = new ContainerView(tab.getPanel(), scheduler);
            // The tabbed pane shows and hides the holder; the view shows and hides the page inside
            JPanel holder = new JPanel(new BorderLayout());
            holder.setOpaque(false);
            holder.setBorder(BorderFactory.createEmptyBorder(
                    ContainerView.GAP, ContainerView.GAP, ContainerView.GAP, ContainerView.GAP
            ));
            holder.add(page.component(), BorderLayout.CENTER);
            pages.add(page);
            tabs.addTab(Parts.text(tab.getTitle()), holder);
            page.start(this);
        }
        int selected = widget.getSelected();
        if (selected >= 0 && selected < tabs.getTabCount() && tabs.getSelectedIndex() != selected) {
            tabs.setSelectedIndex(selected);
        }
    }

    @Override
    void enabledChanged() {
        pages.forEach(SwingView::refresh);
    }

    @Override
    void dispose() {
        super.dispose();
        pages.forEach(SwingView::dispose);
    }
}
