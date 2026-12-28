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

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TerminalTextUtils;
import com.googlecode.lanterna.gui2.AbstractComponent;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.ComponentRenderer;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.ProgressWidget;
import net.emustudio.emulib.ui.Style;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;

/**
 * A bar with the done part, and the text after it. Unknown progress is a moving block.
 */
class ProgressView extends TerminalView<ProgressWidget> {
    private static final int BAR = 20;
    private static final long STEP_MILLIS = 150;

    private final Label label;
    private final Bar bar = new Bar();
    private ScheduledFuture<?> tick;

    ProgressView(ProgressWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new Label(widget.getLabel());
    }

    @Override
    Component component() {
        return bar;
    }

    @Override
    Label label() {
        return label;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    void update() {
        bar.set(widget.getDone(), widget.isUnknown(), widget.getText());
        if (widget.isUnknown() && (tick == null || tick.isDone())) {
            tick = scheduler.later(this::invalidate, STEP_MILLIS);
        }
    }

    @Override
    void applyStyle(Set<Style> style) {
        if (label != null) {
            LabelView.apply(label, style);
        }
    }

    private static final class Bar extends AbstractComponent<Bar> {
        private double done;
        private boolean unknown;
        private String text = "";
        private int phase;

        void set(double done, boolean unknown, String text) {
            if (unknown) {
                phase++;
            }
            if (unknown || this.done != done || this.unknown != unknown || !Objects.equals(this.text, text)) {
                this.done = done;
                this.unknown = unknown;
                this.text = text;
                invalidate();
            }
        }

        @Override
        protected ComponentRenderer<Bar> createDefaultRenderer() {
            return new ComponentRenderer<>() {
                @Override
                public TerminalSize getPreferredSize(Bar component) {
                    int width = BAR + (text.isEmpty() ? 0 : 1 + TerminalTextUtils.getColumnWidth(text));
                    return new TerminalSize(width, 1);
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Bar component) {
                    graphics.applyThemeStyle(component.getThemeDefinition().getNormal());
                    int width = graphics.getSize().getColumns();
                    int bar = text.isEmpty() ? width : Math.min(BAR, width);
                    int filled = (int) Math.round(Math.max(0, Math.min(1, done)) * bar);
                    int block = Math.max(1, bar / 5);
                    int start = (bar <= block) ? 0 : phase % (2 * (bar - block));
                    if (start > bar - block) {
                        start = 2 * (bar - block) - start;
                    }
                    for (int i = 0; i < bar; i++) {
                        boolean on = unknown ? (i >= start && i < start + block) : (i < filled);
                        graphics.setCharacter(i, 0, on ? '█' : '░');
                    }
                    if (!text.isEmpty() && width > bar + 1) {
                        graphics.putString(bar + 1, 0, TerminalTextUtils.fitString(text, width - bar - 1));
                    }
                }
            };
        }
    }
}
