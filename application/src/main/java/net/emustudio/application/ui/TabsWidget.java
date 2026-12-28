/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Tabs;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Panels of which only one is visible.
 */
@ThreadSafe
public final class TabsWidget extends AbstractWidget<Tabs> implements Tabs {
    @GuardedBy("this")
    private final List<Tab> tabs = new ArrayList<>();
    @GuardedBy("this")
    private int selected;

    TabsWidget(AbstractWidget<?> parent) {
        super(Objects.requireNonNull(parent));
    }

    @Override
    public Panel tab(String title) {
        Tab tab = new Tab(title, new PanelWidget(this, PanelWidget.Layout.COLUMN, 1));
        synchronized (this) {
            tabs.add(tab);
        }
        changed();
        return tab.panel;
    }

    @Override
    public Tabs select(Panel tab) {
        synchronized (this) {
            int index = indexOf(tab);
            if (index < 0) {
                throw new IllegalArgumentException("The panel is not a tab of these tabs");
            }
            selected = index;
        }
        changed();
        return this;
    }

    public synchronized List<Tab> getTabs() {
        return List.copyOf(tabs);
    }

    /**
     * Returns the selected tab.
     *
     * @return index; 0 if there are no tabs
     */
    public synchronized int getSelected() {
        return selected;
    }

    /**
     * The user selected a tab.
     *
     * @param index index of the tab
     */
    public synchronized void userSelected(int index) {
        if (index >= 0 && index < tabs.size()) {
            selected = index;
        }
    }

    @GuardedBy("this")
    private int indexOf(Panel panel) {
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).panel == panel) {
                return i;
            }
        }
        return -1;
    }

    /**
     * A tab: its title and its panel.
     */
    public static final class Tab {
        private final String title;
        private final PanelWidget panel;

        Tab(String title, PanelWidget panel) {
            this.title = Objects.requireNonNull(title);
            this.panel = Objects.requireNonNull(panel);
        }

        public String getTitle() {
            return title;
        }

        public PanelWidget getPanel() {
            return panel;
        }
    }
}
