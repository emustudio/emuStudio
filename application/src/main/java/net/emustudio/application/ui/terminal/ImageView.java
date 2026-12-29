/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.BasePane;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.GridLayout;
import com.googlecode.lanterna.gui2.Interactable;
import com.googlecode.lanterna.gui2.Panel;
import net.emustudio.application.ui.ImageWidget;
import net.emustudio.application.ui.TextScreenWidget;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A terminal cannot show pictures, so only text screens of the picture are shown.
 */
class ImageView extends TerminalView<ImageWidget> {
    private final Panel panel = new Panel(new GridLayout(1).setLeftMarginSize(0).setRightMarginSize(0));
    private final List<TerminalView<?>> screens = new ArrayList<>();
    private List<Component> placed = List.of();
    private int parts; // how many of them were read

    ImageView(ImageWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        panel.setPreferredSize(TerminalSize.ZERO);
    }

    @Override
    Component component() {
        return panel;
    }

    @Override
    List<TerminalView<?>> children() {
        return screens;
    }

    @Override
    void update() {
        List<ImageWidget.Part> all = widget.getParts();
        for (ImageWidget.Part part : all.subList(parts, all.size())) {
            if (part.widget instanceof TextScreenWidget) {
                TerminalView<?> view = Views.create(part.widget, scheduler);
                screens.add(view);
                view.start(this);
            }
        }
        parts = all.size();
        place();
    }

    @Override
    void enabledChanged(boolean enabled) {
        screens.forEach(TerminalView::refresh);
    }

    @Override
    void childVisibilityChanged() {
        place();
    }

    @Override
    void dispose() {
        super.dispose();
        screens.forEach(TerminalView::dispose);
    }

    private void place() {
        List<Component> shown = screens.stream()
                .filter(TerminalView::isShownVisible).map(TerminalView::component).collect(Collectors.toList());
        panel.setPreferredSize(shown.isEmpty() ? TerminalSize.ZERO : null);
        if (shown.equals(placed)) {
            return;
        }
        placed = shown;
        BasePane pane = panel.getBasePane();
        Interactable focus = (pane == null) ? null : pane.getFocusedInteractable();
        panel.removeAllComponents();
        for (Component screen : shown) {
            panel.addComponent(screen, GridLayout.createLayoutData(
                    GridLayout.Alignment.FILL, GridLayout.Alignment.FILL, true, true
            ));
        }
        if (focus != null && focus.getBasePane() == pane && pane.getFocusedInteractable() == null) {
            pane.setFocusedInteractable(focus);
        }
    }
}
