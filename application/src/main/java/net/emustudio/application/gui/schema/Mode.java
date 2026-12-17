/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Mouse interaction state of the schema drawing panel. Each event handler returns the next mode. */
abstract class Mode {
    enum SelectMode {
        MOVING, MODELING, RESIZING, SELECTING
    }

    protected final DrawingPanel panel;
    protected final DrawingModel drawingModel;
    protected final Schema schema;

    Mode(DrawingPanel panel, DrawingModel drawingModel) {
        this.panel = Objects.requireNonNull(panel);
        this.drawingModel = Objects.requireNonNull(drawingModel);
        this.schema = Objects.requireNonNull(panel.getSchema());
    }

    static Map<SelectMode, Mode> all(DrawingPanel panel, DrawingModel drawingModel) {
        Map<SelectMode, Mode> modes = new EnumMap<>(SelectMode.class);
        modes.put(SelectMode.MOVING, new MovingMode(panel, drawingModel));
        modes.put(SelectMode.MODELING, new ModelingMode(panel, drawingModel));
        modes.put(SelectMode.RESIZING, new ResizingMode(panel, drawingModel));
        modes.put(SelectMode.SELECTING, new SelectingMode(panel, drawingModel));
        return modes;
    }

    public abstract void drawTemporaryGraphics(Graphics2D graphics);

    public abstract SelectMode mouseClicked(MouseEvent e);

    public abstract SelectMode mousePressed(MouseEvent e);

    public abstract SelectMode mouseReleased(MouseEvent e);

    public abstract SelectMode mouseDragged(MouseEvent e);

    public abstract SelectMode mouseMoved(MouseEvent e);
}
