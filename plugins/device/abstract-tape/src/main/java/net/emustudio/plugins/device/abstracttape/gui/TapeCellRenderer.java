/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.gui;

import net.emustudio.plugins.device.abstracttape.AbstractTapeContextImpl;

import javax.swing.*;
import java.awt.*;
import java.util.Objects;

public class TapeCellRenderer extends DefaultListCellRenderer {
    private final AbstractTapeContextImpl tapeContext;

    TapeCellRenderer(AbstractTapeContextImpl tapeContext) {
        this.tapeContext = Objects.requireNonNull(tapeContext);
    }

    @Override
    public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
        super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);

        if (tapeContext.highlightCurrentPosition() && (tapeContext.getHeadPosition() == index)) {
            Color highlight = UIManager.getColor("emuStudio.currentPositionBackground");
            if (highlight != null) {
                setBackground(highlight);
                setForeground(list.getForeground());
            }
        }

        return this;
    }
}
