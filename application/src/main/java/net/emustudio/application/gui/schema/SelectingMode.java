/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;


import java.awt.*;
import java.awt.event.MouseEvent;

class SelectingMode extends Mode {

    SelectingMode(DrawingPanel panel, DrawingModel drawingModel) {
        super(panel, drawingModel);
    }

    @Override
    public void drawTemporaryGraphics(Graphics2D graphics) {
        if ((drawingModel.selectionStart != null) && (drawingModel.selectionEnd != null)) {
            graphics.setColor(SchemaPalette.current().selection);
            graphics.setStroke(DrawingPanel.DASHED_LINE);

            Rectangle selection = selection();
            graphics.drawRect(selection.x, selection.y, selection.width, selection.height);
        }
    }

    @Override
    public SelectMode mouseClicked(MouseEvent e) {
        return SelectMode.SELECTING;
    }

    @Override
    public SelectMode mousePressed(MouseEvent e) {
        return SelectMode.SELECTING;
    }

    @Override
    public SelectMode mouseReleased(MouseEvent e) {
        if (drawingModel.selectionEnd == null) {
            drawingModel.selectionEnd = e.getPoint();
        }
        Rectangle selection = selection();
        schema.select(selection.x, selection.y, selection.width, selection.height);

        drawingModel.selectionStart = null;
        drawingModel.selectionEnd = null;
        return SelectMode.MOVING;
    }

    @Override
    public SelectMode mouseDragged(MouseEvent e) {
        drawingModel.selectionEnd = e.getPoint();
        return SelectMode.SELECTING;
    }

    @Override
    public SelectMode mouseMoved(MouseEvent e) {
        return SelectMode.SELECTING;
    }

    private Rectangle selection() {
        Point start = drawingModel.selectionStart;
        Point end = drawingModel.selectionEnd;
        return new Rectangle(Math.min(start.x, end.x), Math.min(start.y, end.y),
                Math.abs(end.x - start.x), Math.abs(end.y - start.y));
    }
}
