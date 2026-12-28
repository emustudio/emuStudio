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

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.AbstractInteractableComponent;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.InteractableRenderer;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import com.googlecode.lanterna.graphics.ThemeDefinition;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.SliderWidget;
import net.emustudio.emulib.ui.Style;

import java.util.Set;

/**
 * A slider moved by arrows, Page Up/Down, Home and End.
 */
class SliderView extends TerminalView<SliderWidget> {
    private static final int TRACK = 20;

    private final Label label;
    private final Slider slider = new Slider();

    SliderView(SliderWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.label = widget.getLabel().isEmpty() ? null : new Label(widget.getLabel());
    }

    @Override
    Component component() {
        return slider;
    }

    @Override
    Label label() {
        return label;
    }

    @Override
    boolean usesKey(KeyStroke key) {
        return step(key) != 0 && !key.isCtrlDown() && !key.isAltDown();
    }

    @Override
    void update() {
        slider.setValue(widget.getValue());
    }

    @Override
    void applyStyle(Set<Style> style) {
        if (label != null) {
            LabelView.apply(label, style);
        }
    }

    private int step(KeyStroke key) {
        int range = widget.getMax() - widget.getMin();
        int page = Math.max(1, range / 10);
        switch (key.getKeyType()) {
            case ArrowLeft:
            case ArrowDown:
                return -1;
            case ArrowRight:
            case ArrowUp:
                return 1;
            case PageDown:
                return -page;
            case PageUp:
                return page;
            case Home:
                return Integer.MIN_VALUE;
            case End:
                return Integer.MAX_VALUE;
            default:
                return 0;
        }
    }

    private final class Slider extends AbstractInteractableComponent<Slider> {
        private int value;

        void setValue(int value) {
            if (this.value != value) {
                this.value = value;
                invalidate();
            }
        }

        @Override
        protected Result handleKeyStroke(KeyStroke keyStroke) {
            int step = step(keyStroke);
            if (step == 0 || keyStroke.isCtrlDown() || keyStroke.isAltDown()) {
                return super.handleKeyStroke(keyStroke);
            }
            long moved = (long) value + step;
            int next = (int) Math.max(widget.getMin(), Math.min(widget.getMax(), moved));
            if (next != value) {
                widget.userMoved(next);
                setValue(widget.getValue());
            }
            return Result.HANDLED;
        }

        @Override
        protected InteractableRenderer<Slider> createDefaultRenderer() {
            return new InteractableRenderer<>() {
                @Override
                public TerminalPosition getCursorLocation(Slider component) {
                    return null;
                }

                @Override
                public TerminalSize getPreferredSize(Slider component) {
                    return new TerminalSize(TRACK + 1 + digits(), 1);
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Slider component) {
                    ThemeDefinition theme = component.getThemeDefinition();
                    graphics.applyThemeStyle(component.isFocused() ? theme.getActive() : theme.getNormal());
                    int min = widget.getMin();
                    int range = Math.max(1, widget.getMax() - min);
                    int track = Math.max(2, graphics.getSize().getColumns() - 1 - digits());
                    int thumb = (int) Math.round((double) (value - min) * (track - 1) / range);
                    for (int i = 0; i < track; i++) {
                        graphics.setCharacter(i, 0, (i == thumb) ? '█' : '─');
                    }
                    graphics.putString(track + 1, 0, String.valueOf(value));
                }
            };
        }

        private int digits() {
            return Math.max(String.valueOf(widget.getMin()).length(), String.valueOf(widget.getMax()).length());
        }
    }
}
