/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.EmptySpace;
import net.emustudio.application.ui.ImageWidget;

/**
 * A terminal cannot show pictures, so nothing is shown.
 */
class ImageView extends TerminalView<ImageWidget> {
    private final EmptySpace space = new EmptySpace(TerminalSize.ZERO);

    ImageView(ImageWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    Component component() {
        return space;
    }

    @Override
    void update() {
    }
}
