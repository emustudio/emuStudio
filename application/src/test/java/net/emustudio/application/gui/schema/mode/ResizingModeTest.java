/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.mode;

import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.gui.schema.DrawingModel;
import net.emustudio.application.gui.schema.DrawingPanel;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaTestSupport;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.Test;

import java.awt.*;
import java.awt.event.MouseEvent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class ResizingModeTest {

    @Test
    public void basicMethodsStayInResizingMode() {
        DrawingPanel panel = new DrawingPanel(mock(Schema.class));
        DrawingModel model = new DrawingModel();
        ResizingMode mode = new ResizingMode(panel, model);
        Graphics2D graphics = SchemaTestSupport.createGraphics();
        try {
            mode.drawTemporaryGraphics(graphics);
        } finally {
            graphics.dispose();
        }

        assertEquals(ModeSelector.SelectMode.RESIZING, mode.mouseClicked(
                SchemaTestSupport.mouseEvent(panel, java.awt.event.MouseEvent.MOUSE_CLICKED, java.awt.event.MouseEvent.BUTTON1, 1, 1)
        ));
        assertEquals(ModeSelector.SelectMode.RESIZING, mode.mousePressed(
                SchemaTestSupport.mouseEvent(panel, java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.BUTTON1, 1, 1)
        ));
        assertEquals(ModeSelector.SelectMode.RESIZING, mode.mouseMoved(
                SchemaTestSupport.mouseEvent(panel, java.awt.event.MouseEvent.MOUSE_MOVED, java.awt.event.MouseEvent.NOBUTTON, 1, 1)
        ));
    }

    @Test
    public void draggingWithoutElementJustKeepsResizingMode() {
        DrawingPanel panel = new DrawingPanel(mock(Schema.class));
        DrawingModel model = new DrawingModel();
        ResizingMode mode = new ResizingMode(panel, model);

        assertEquals(ModeSelector.SelectMode.RESIZING, mode.mouseDragged(
                SchemaTestSupport.mouseEvent(panel, java.awt.event.MouseEvent.MOUSE_DRAGGED, java.awt.event.MouseEvent.BUTTON1, 20, 30)
        ));
    }

    @Test
    public void draggingOnMeasuredBorderResizesElementAndReleaseReturnsMoving() {
        DrawingPanel panel = new DrawingPanel(mock(Schema.class));
        DrawingModel model = new DrawingModel();
        Element element = measuredElement();
        model.tmpElem1 = element;

        int oldWidth = element.getWidth();
        Rectangle rect = element.getRectangle();
        ResizingMode mode = new ResizingMode(panel, model);

        press(mode, panel, rect.x + rect.width, element.getY());
        assertEquals(ModeSelector.SelectMode.RESIZING, mode.mouseDragged(
                SchemaTestSupport.mouseEvent(panel, java.awt.event.MouseEvent.MOUSE_DRAGGED, java.awt.event.MouseEvent.BUTTON1, rect.x + rect.width + 20, element.getY())
        ));
        assertTrue(element.getWidth() > oldWidth);
        assertEquals(ModeSelector.SelectMode.MOVING, mode.mouseReleased(
                SchemaTestSupport.mouseEvent(panel, java.awt.event.MouseEvent.MOUSE_RELEASED, java.awt.event.MouseEvent.BUTTON1, rect.x + rect.width + 4, element.getY())
        ));
    }

    @Test
    public void draggingFromTopBottomAndLeftBordersKeepsOppositeEdgeInPlace() {
        DrawingPanel panel = new DrawingPanel(mock(Schema.class));
        Element topElement = measuredElement();
        DrawingModel topModel = new DrawingModel();
        topModel.tmpElem1 = topElement;
        ResizingMode topMode = new ResizingMode(panel, topModel);
        Rectangle topRect = topElement.getRectangle();
        press(topMode, panel, topElement.getX(), topRect.y);
        assertEquals(ModeSelector.SelectMode.RESIZING, topMode.mouseDragged(
                SchemaTestSupport.mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, topElement.getX(), topRect.y - 15)
        ));
        assertEquals(new Rectangle(topRect.x, topRect.y - 15, topRect.width, topRect.height + 15), topElement.getRectangle());

        Element bottomElement = measuredElement();
        DrawingModel bottomModel = new DrawingModel();
        bottomModel.tmpElem1 = bottomElement;
        ResizingMode bottomMode = new ResizingMode(panel, bottomModel);
        Rectangle bottomRect = bottomElement.getRectangle();
        press(bottomMode, panel, bottomElement.getX(), bottomRect.y + bottomRect.height);
        assertEquals(ModeSelector.SelectMode.RESIZING, bottomMode.mouseDragged(
                SchemaTestSupport.mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, bottomElement.getX(), bottomRect.y + bottomRect.height + 15)
        ));
        assertEquals(new Rectangle(bottomRect.x, bottomRect.y, bottomRect.width, bottomRect.height + 15), bottomElement.getRectangle());

        Element leftElement = measuredElement();
        DrawingModel leftModel = new DrawingModel();
        leftModel.tmpElem1 = leftElement;
        ResizingMode leftMode = new ResizingMode(panel, leftModel);
        Rectangle leftRect = leftElement.getRectangle();
        press(leftMode, panel, leftRect.x, leftElement.getY());
        assertEquals(ModeSelector.SelectMode.RESIZING, leftMode.mouseDragged(
                SchemaTestSupport.mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, leftRect.x - 15, leftElement.getY())
        ));
        assertEquals(new Rectangle(leftRect.x - 15, leftRect.y, leftRect.width + 15, leftRect.height), leftElement.getRectangle());
    }

    @Test
    public void pressingAwayFromBordersLeavesElementSizeUntouched() {
        DrawingPanel panel = new DrawingPanel(mock(Schema.class));
        DrawingModel model = new DrawingModel();
        Element element = measuredElement();
        model.tmpElem1 = element;
        ResizingMode mode = new ResizingMode(panel, model);
        press(mode, panel, element.getX(), element.getY());

        int width = element.getWidth();
        int height = element.getHeight();

        assertEquals(ModeSelector.SelectMode.RESIZING, mode.mouseDragged(
                SchemaTestSupport.mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, element.getX() + width / 2, element.getY())
        ));
        assertEquals(width, element.getWidth());
        assertEquals(height, element.getHeight());
    }

    private Element measuredElement() {
        Element element = new Element(P.of(100, 100), PLUGIN_TYPE.COMPILER, "compiler", "compiler.jar");
        Graphics2D graphics = SchemaTestSupport.createGraphics();
        try {
            element.measure(graphics);
        } finally {
            graphics.dispose();
        }
        return element;
    }

    private void press(ResizingMode mode, DrawingPanel panel, int x, int y) {
        mode.mousePressed(SchemaTestSupport.mouseEvent(panel, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, x, y));
    }
}
