/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import java.util.Objects;

abstract class AbstractMode implements Mode {
    protected final DrawingPanel panel;
    protected final DrawingModel drawingModel;
    protected final Schema schema;

    AbstractMode(DrawingPanel panel, DrawingModel drawingModel) {
        this.panel = Objects.requireNonNull(panel);
        this.drawingModel = Objects.requireNonNull(drawingModel);
        this.schema = Objects.requireNonNull(panel.getSchema());
    }
}
