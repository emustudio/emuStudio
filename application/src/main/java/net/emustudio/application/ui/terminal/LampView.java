/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TerminalTextUtils;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.gui2.AbstractComponent;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.ComponentRenderer;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.LampWidget;

/**
 * A lamp in front of its label. A lamp with its own pictures is below the label, like in the Swing window.
 */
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
    boolean isCentered() {
        return widget.getImage() != null;
    }

    @Override
    void update() {
        lamp.show(widget.isOn(), widget.getImage() != null);
    }

    private static final class Lamp extends AbstractComponent<Lamp> {
        private final String label;
        private boolean on;
        private boolean labelAbove;

        Lamp(String label) {
            this.label = label;
        }

        void show(boolean on, boolean labelAbove) {
            if (this.on != on || this.labelAbove != labelAbove) {
                this.on = on;
                this.labelAbove = labelAbove;
                invalidate();
            }
        }

        @Override
        protected ComponentRenderer<Lamp> createDefaultRenderer() {
            return new ComponentRenderer<>() {
                @Override
                public TerminalSize getPreferredSize(Lamp component) {
                    if (label.isEmpty()) {
                        return new TerminalSize(1, 1);
                    }
                    int width = TerminalTextUtils.getColumnWidth(label);
                    return labelAbove ? new TerminalSize(width, 2) : new TerminalSize(2 + width, 1);
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Lamp component) {
                    graphics.applyThemeStyle(component.getThemeDefinition().getNormal());
                    boolean above = labelAbove && !label.isEmpty();
                    graphics.putString(above ? 0 : 2, 0, label);
                    graphics.setForegroundColor(on ? ON : OFF);
                    int x = above ? (TerminalTextUtils.getColumnWidth(label) - 1) / 2 : 0;
                    graphics.setCharacter(x, above ? 1 : 0, on ? '●' : '○');
                }
            };
        }
    }
}
