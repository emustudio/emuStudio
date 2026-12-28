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
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.gui2.AbstractComponent;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.ComponentRenderer;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.LampWidget;

class LampView extends TerminalView<LampWidget> {
    private static final TextColor ON = TextColor.ANSI.GREEN_BRIGHT;
    private static final TextColor OFF = TextColor.ANSI.BLACK_BRIGHT;

    private final Lamp lamp;

    LampView(LampWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.lamp = new Lamp(widget.getLabel());
    }

    @Override
    Component component() {
        return lamp;
    }

    @Override
    void update() {
        lamp.setOn(widget.isOn());
    }

    private static final class Lamp extends AbstractComponent<Lamp> {
        private final String label;
        private boolean on;

        Lamp(String label) {
            this.label = label;
        }

        void setOn(boolean on) {
            if (this.on != on) {
                this.on = on;
                invalidate();
            }
        }

        @Override
        protected ComponentRenderer<Lamp> createDefaultRenderer() {
            return new ComponentRenderer<>() {
                @Override
                public TerminalSize getPreferredSize(Lamp component) {
                    int width = label.isEmpty() ? 1 : 2 + TerminalTextUtils.getColumnWidth(label);
                    return new TerminalSize(width, 1);
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Lamp component) {
                    graphics.applyThemeStyle(component.getThemeDefinition().getNormal());
                    graphics.putString(2, 0, label);
                    graphics.setForegroundColor(on ? ON : OFF);
                    graphics.setCharacter(0, 0, on ? '●' : '○');
                }
            };
        }
    }
}
