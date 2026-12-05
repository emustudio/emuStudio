/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.mode;

import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.schema.DrawingModel;
import net.emustudio.application.gui.schema.DrawingPanel;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.gui.schema.mode.ModeSelector.SelectMode;

import java.awt.*;
import java.awt.event.MouseEvent;

class ResizingMode extends AbstractMode {
    private enum Edge { TOP, LEFT, BOTTOM, RIGHT }

    private Edge edge;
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
            edge = findEdge(element, start);
        }
        return SelectMode.RESIZING;
    }

    @Override
    public SelectMode mouseReleased(MouseEvent e) {
        edge = null;
        drawingModel.tmpElem1 = null;
        return SelectMode.MOVING;
    }

    private Edge findEdge(Element element, Point point) {
        if (element.crossesBottomBorder(point)) {
            return Edge.BOTTOM;
        } else if (element.crossesLeftBorder(point)) {
            return Edge.LEFT;
        } else if (element.crossesRightBorder(point)) {
            return Edge.RIGHT;
        } else if (element.crossesTopBorder(point)) {
            return Edge.TOP;
        }
        return null;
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

        element.setSize(width, height);
        int left = edge == Edge.LEFT ? original.x + original.width - element.getWidth() : original.x;
        int top = edge == Edge.TOP ? original.y + original.height - element.getHeight() : original.y;
        element.move(P.of(left + element.getWidth() / 2, top + element.getHeight() / 2));
        return SelectMode.RESIZING;
    }

    @Override
    public SelectMode mouseMoved(MouseEvent e) {
        return SelectMode.RESIZING;
    }

}
