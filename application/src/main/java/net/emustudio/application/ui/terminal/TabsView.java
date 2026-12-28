/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TerminalTextUtils;
import com.googlecode.lanterna.graphics.ThemeDefinition;
import com.googlecode.lanterna.gui2.AbstractInteractableComponent;
import com.googlecode.lanterna.gui2.BasePane;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.GridLayout;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.InteractableRenderer;
import com.googlecode.lanterna.gui2.Panel;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import net.emustudio.application.ui.TabsWidget;

import java.util.ArrayList;
import java.util.List;

/**
 * A bar of tab titles above the selected page. Left and Right on the bar select the tab.
 */
class TabsView extends TerminalView<TabsWidget> {
    private final Panel panel = new Panel(new GridLayout(1)
            .setLeftMarginSize(0).setRightMarginSize(0).setVerticalSpacing(0));
    private final Panel holder = new Panel(new GridLayout(1)
            .setLeftMarginSize(0).setRightMarginSize(0).setVerticalSpacing(0));
    private final Bar bar = new Bar();
    private final List<ContainerView> pages = new ArrayList<>();
    private final List<String> titles = new ArrayList<>();
    private int shownPage = -1;

    TabsView(TabsWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        panel.addComponent(bar, GridLayout.createLayoutData(
                GridLayout.Alignment.FILL, GridLayout.Alignment.BEGINNING, true, false
        ));
        panel.addComponent(holder, GridLayout.createLayoutData(
                GridLayout.Alignment.FILL, GridLayout.Alignment.FILL, true, true
        ));
    }

    @Override
    Component component() {
        return panel;
    }

    @Override
    Interactable focused() {
        return bar;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        boolean arrow = key.getKeyType() == KeyType.ArrowLeft || key.getKeyType() == KeyType.ArrowRight;
        return arrow && !key.isCtrlDown() && !key.isAltDown();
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
    List<TerminalView<?>> children() {
        return List.copyOf(pages);
    }

    @Override
    void update() {
        List<TabsWidget.Tab> current = widget.getTabs();
        for (int i = pages.size(); i < current.size(); i++) {
            TabsWidget.Tab tab = current.get(i);
            ContainerView page = new ContainerView(tab.getPanel(), scheduler);
            pages.add(page);
            titles.add(tab.getTitle());
            page.start(this);
        }
        int selected = widget.getSelected();
        if (selected >= 0 && selected < pages.size() && selected != shownPage) {
            show(selected);
        }
        bar.invalidate();
    }

    @Override
    void enabledChanged(boolean enabled) {
        super.enabledChanged(enabled);
        pages.forEach(TerminalView::refresh);
    }

    @Override
    void dispose() {
        super.dispose();
        pages.forEach(TerminalView::dispose);
    }

    private void show(int index) {
        shownPage = index;
        BasePane pane = panel.getBasePane();
        holder.removeAllComponents();
        holder.addComponent(pages.get(index).component(), GridLayout.createLayoutData(
                GridLayout.Alignment.FILL, GridLayout.Alignment.FILL, true, true
        ));
        if (pane != null && pane.getFocusedInteractable() != null
                && pane.getFocusedInteractable().getBasePane() == null) {
            pane.setFocusedInteractable(bar);
        }
    }

    private final class Bar extends AbstractInteractableComponent<Bar> {

        @Override
        protected Result handleKeyStroke(KeyStroke key) {
            if (!usesKey(key) || pages.isEmpty()) {
                return super.handleKeyStroke(key);
            }
            int next = shownPage + ((key.getKeyType() == KeyType.ArrowLeft) ? -1 : 1);
            if (next >= 0 && next < pages.size()) {
                show(next);
                widget.userSelected(next);
                invalidate();
            }
            return Result.HANDLED;
        }

        @Override
        protected InteractableRenderer<Bar> createDefaultRenderer() {
            return new InteractableRenderer<>() {
                @Override
                public TerminalPosition getCursorLocation(Bar component) {
                    return null;
                }

                @Override
                public TerminalSize getPreferredSize(Bar component) {
                    int width = 0;
                    for (String title : titles) {
                        width += TerminalTextUtils.getColumnWidth(title) + 3;
                    }
                    return new TerminalSize(Math.max(1, width), 1);
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Bar component) {
                    ThemeDefinition theme = component.getThemeDefinition();
                    graphics.applyThemeStyle(theme.getNormal());
                    graphics.fill(' ');
                    int x = 0;
                    for (int i = 0; i < titles.size(); i++) {
                        String title = " " + titles.get(i) + " ";
                        if (i == shownPage) {
                            if (component.isFocused()) {
                                graphics.applyThemeStyle(theme.getSelected());
                            } else {
                                graphics.enableModifiers(SGR.REVERSE);
                            }
                        }
                        graphics.putString(x, 0, title);
                        graphics.applyThemeStyle(theme.getNormal());
                        x += TerminalTextUtils.getColumnWidth(title);
                        if (i < titles.size() - 1) {
                            graphics.setCharacter(x, 0, '│');
                            x++;
                        }
                    }
                }
            };
        }
    }
}
