/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
    boolean isCentered() {
        return widget.isCentered();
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
