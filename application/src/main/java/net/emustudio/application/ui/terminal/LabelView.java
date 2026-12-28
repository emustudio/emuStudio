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
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.Label;
import net.emustudio.application.ui.LabelWidget;
import net.emustudio.emulib.ui.Style;

import java.util.Set;

class LabelView extends TerminalView<LabelWidget> {
    private final Label label = new Label("");

    LabelView(LabelWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    Component component() {
        return label;
    }

    @Override
    void update() {
        String text = widget.getText();
        if (!text.equals(label.getText())) {
            label.setText(text);
        }
    }

    @Override
    void applyStyle(Set<Style> style) {
        apply(label, style);
    }

    static void apply(Label label, Set<Style> style) {
        label.setForegroundColor(TerminalStyles.foreground(style));
        Set<SGR> effects = TerminalStyles.effects(style);
        for (SGR sgr : SGR.values()) {
            if (effects.contains(sgr)) {
                label.addStyle(sgr);
            } else {
                label.removeStyle(sgr);
            }
        }
    }
}
