/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import java.util.Map;

class ModeSelector {
    private final Map<SelectMode, Mode> modes;
    private Mode currentMode;

    ModeSelector(DrawingPanel panel, DrawingModel drawingModel) {
        modes = Map.of(
                SelectMode.MOVING, new MovingMode(panel, drawingModel),
                SelectMode.MODELING, new ModelingMode(panel, drawingModel),
                SelectMode.RESIZING, new ResizingMode(panel, drawingModel),
                SelectMode.SELECTING, new SelectingMode(panel, drawingModel)
        );
    }

    void select(SelectMode mode) {
        currentMode = modes.get(mode);
    }

    Mode get() {
        return currentMode;
    }

    enum SelectMode {
        MOVING, MODELING, RESIZING, SELECTING
    }
}
