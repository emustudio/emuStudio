/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;


import java.awt.*;
import java.awt.event.MouseEvent;

class ResizingMode extends Mode {
    private Element.Border edge;
    private Point start;
    private Rectangle original;

    ResizingMode(DrawingPanel panel, DrawingModel drawingModel) {
        super(panel, drawingModel);
    }

    @Override
    public void drawTemporaryGraphics(Graphics2D graphics) {
    }

    @Override
    public SelectMode mouseClicked(MouseEvent e) {
        return SelectMode.RESIZING;
    }

    @Override
    public SelectMode mousePressed(MouseEvent e) {
        Element element = drawingModel.tmpElem1;
        if (element != null && e.getButton() == MouseEvent.BUTTON1) {
            start = e.getPoint();
            original = element.getRectangle();
            edge = element.borderAt(start);
        }
        return SelectMode.RESIZING;
    }

    @Override
    public SelectMode mouseReleased(MouseEvent e) {
        edge = null;
        drawingModel.tmpElem1 = null;
        return SelectMode.MOVING;
    }

    @Override
    public SelectMode mouseDragged(MouseEvent e) {
        Element element = drawingModel.tmpElem1;
        if (edge == null || element == null) {
            return SelectMode.RESIZING;
        }

        int dx = e.getX() - start.x;
        int dy = e.getY() - start.y;
        int width = original.width;
        int height = original.height;
        switch (edge) {
            case TOP:
                height -= Math.max(dy, -Math.max(0, original.y));
                break;
            case BOTTOM:
                height += dy;
                break;
            case LEFT:
                width -= Math.max(dx, -Math.max(0, original.x));
                break;
            case RIGHT:
                width += dx;
                break;
        }

        int previousWidth = element.getWidth();
        int previousHeight = element.getHeight();
        element.setSize(width, height);
        int left = edge == Element.Border.LEFT ? original.x + original.width - element.getWidth() : original.x;
        int top = edge == Element.Border.TOP ? original.y + original.height - element.getHeight() : original.y;
        element.move(P.of(left + element.getWidth() / 2, top + element.getHeight() / 2));
        if (element.getWidth() > previousWidth || element.getHeight() > previousHeight) {
            schema.pushOverlappingElements(element, edge);
        }
        return SelectMode.RESIZING;
    }

    @Override
    public SelectMode mouseMoved(MouseEvent e) {
        return SelectMode.RESIZING;
    }

}
