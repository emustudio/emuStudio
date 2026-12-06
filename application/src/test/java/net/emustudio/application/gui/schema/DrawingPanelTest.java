/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.formdev.flatlaf.FlatLightLaf;
import net.emustudio.application.gui.AbstractSwingTest;
import org.junit.Test;

import javax.swing.LookAndFeel;
import javax.swing.UIManager;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.Mockito.*;

public class DrawingPanelTest extends AbstractSwingTest {

    @Test
    public void setToolUpdatesDrawingModelAndMode() throws Exception {
        Schema schema = mockSchemaForPanel();
        DrawingPanel panel = new DrawingPanel(schema);

        panel.setTool(DrawingPanel.Tool.TOOL_DEVICE, "device.jar");

        DrawingModel drawingModel = SchemaTestSupport.getField(panel, "drawingModel", DrawingModel.class);
        Object modeSelector = SchemaTestSupport.getField(panel, "mode", Object.class);
        Object currentMode = modeSelector.getClass().getMethod("get").invoke(modeSelector);

        assertEquals(DrawingPanel.Tool.TOOL_DEVICE, drawingModel.drawTool);
        assertEquals("device.jar", drawingModel.pluginFileName);
        assertEquals("ModelingMode", currentMode.getClass().getSimpleName());

        panel.setTool(null, null);
        currentMode = modeSelector.getClass().getMethod("get").invoke(modeSelector);

        assertEquals(null, drawingModel.drawTool);
        assertEquals("MovingMode", currentMode.getClass().getSimpleName());
    }

    @Test
    public void gridDirectionCancelAndToolListenersUpdateStateAndDelegateToSchema() throws Exception {
        Schema schema = mockSchemaForPanel();
        DrawingPanel panel = new DrawingPanel(schema);
        final AtomicInteger toolUseCount = new AtomicInteger();
        panel.addToolListener(new DrawingPanel.ToolListener() {
            @Override
            public void toolWasUsed() {
                toolUseCount.incrementAndGet();
            }
        });

        panel.setTool(DrawingPanel.Tool.TOOL_CONNECTION, "connection.jar");
        panel.setFutureLineDirection(false);
        panel.setUsingGrid(false);
        panel.setGridGap(25);
        panel.fireToolWasUsed();
        panel.cancelDrawing();

        DrawingModel drawingModel = SchemaTestSupport.getField(panel, "drawingModel", DrawingModel.class);
        assertFalse(drawingModel.bidirectional);
        assertEquals(DrawingPanel.Tool.TOOL_NOTHING, drawingModel.drawTool);
        assertEquals(1, toolUseCount.get());
        verify(schema).setUseSchemaGrid(false);
        verify(schema).setSchemaGridGap(25);
    }

    @Test
    public void enabledGridDrawsLightGrayDotsAlongRowsAndColumns() throws Exception {
        onEdt(() -> {
            LookAndFeel original = UIManager.getLookAndFeel();
            try {
                FlatLightLaf.setup();
                Schema schema = mockSchemaForPanel();
                DrawingPanel panel = new DrawingPanel(schema);
                panel.setSize(60, 60);
                BufferedImage image = new BufferedImage(60, 60, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = image.createGraphics();
                try {
                    graphics.setClip(0, 0, 60, 60);
                    panel.paintComponent(graphics);
                    assertEquals(0xffdddddd, image.getRGB(20, 10));
                    assertEquals(0xffdddddd, image.getRGB(10, 20));
                    assertEquals(0xffffffff, image.getRGB(20, 11));
                    assertEquals(0xffffffff, image.getRGB(11, 20));

                    when(schema.useSchemaGrid()).thenReturn(false);
                    panel.paintComponent(graphics);
                    assertEquals(0xffffffff, image.getRGB(20, 10));
                    assertEquals(0xffffffff, image.getRGB(10, 20));
                } finally {
                    graphics.dispose();
                }
            } finally {
                UIManager.setLookAndFeel(original);
            }
            return null;
        });
    }

    private Schema mockSchemaForPanel() {
        Schema schema = mock(Schema.class);
        when(schema.useSchemaGrid()).thenReturn(true);
        when(schema.getSchemaGridGap()).thenReturn(20);
        when(schema.getAllElements()).thenReturn(Collections.emptyList());
        when(schema.getConnectionLines()).thenReturn(Collections.emptyList());
        return schema;
    }
}
