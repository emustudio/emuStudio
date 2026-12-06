/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * KISS, YAGNI, DRY
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 2 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along
 *  with this program; if not, write to the Free Software Foundation, Inc.,
 *  51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */
package net.emustudio.application.gui.schema;

import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.schema.elements.ConnectionLine;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.gui.schema.mode.ModeSelector;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class DrawingPanel extends JPanel implements MouseListener, MouseMotionListener {
    private final static float[] DASH = {10.0f};
    public final static BasicStroke DASHED_LINE = new BasicStroke(
            1.0f,
            BasicStroke.CAP_BUTT,
            BasicStroke.JOIN_MITER,
            10.0f,
            DASH,
            0.0f);
    private final List<ToolListener> toolListeners = new ArrayList<>();
    private final ModeSelector mode;
    private final DrawingModel drawingModel = new DrawingModel();
    private final Schema schema;
    private double zoom = 1;
    private int originX;
    private int originY;
    private boolean resizing;
    private Consumer<Point> placement;
    private BooleanSupplier canInteract = () -> true;
    private Runnable onInteraction = () -> {};
    private Map<Element, String> warnings = Map.of();
    private Element previewFrom;
    private Element previewTo;

    public DrawingPanel(Schema schema) {
        this.schema = Objects.requireNonNull(schema);

        mode = new ModeSelector(this, drawingModel);
        mode.select(ModeSelector.SelectMode.MOVING);

        setDoubleBuffered(true);
        setOpaque(true);
        setToolTipText("");
    }

    @Override
    public void updateUI() {
        super.updateUI();
        setBackground(SchemaPalette.current().background);
    }

    public void addToolListener(ToolListener listener) {
        toolListeners.add(listener);
    }

    public void fireToolWasUsed() {
        toolListeners.forEach(ToolListener::toolWasUsed);
    }

    public void setUsingGrid(boolean useGrid) {
        schema.setUseSchemaGrid(useGrid);
        repaint();
    }

    public void setGridGap(int gridGap) {
        schema.setSchemaGridGap(gridGap);
        repaint();
    }

    @Override
    public void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D graphics = (Graphics2D) g.create();
        try {
            schema.measure(graphics);
            correctPanelSize();
            graphics.scale(zoom, zoom);
            graphics.translate(originX, originY);
            SchemaPalette palette = SchemaPalette.current();
            paintGrid(graphics, palette);
            schema.draw(graphics, false, palette);
            mode.get().drawTemporaryGraphics(graphics);
            if (previewTo != null) {
                highlightProvider(graphics, palette);
            }
            warnings.forEach((element, status) -> drawWarning(graphics, element, status));
        } finally {
            graphics.dispose();
        }
    }

    public Schema getSchema() {
        return schema;
    }

    public void cancelDrawing() {
        resizing = false;
        drawingModel.clear();
    }

    public void setTool(Tool tool, String fileName) {
        placement = null;
        cancelDrawing();

        drawingModel.drawTool = tool;
        drawingModel.pluginFileName = fileName;

        if ((tool == null) || (tool == Tool.TOOL_NOTHING)) {
            mode.select(ModeSelector.SelectMode.MOVING);
        } else {
            mode.select(ModeSelector.SelectMode.MODELING);
        }
        repaint();
    }

    public void setFutureLineDirection(boolean bidirectional) {
        drawingModel.bidirectional = bidirectional;
    }

    public void setPlacement(Consumer<Point> placement) {
        setTool(Tool.TOOL_NOTHING, null);
        this.placement = placement;
        setCursor(Cursor.getPredefinedCursor(placement == null ? Cursor.DEFAULT_CURSOR : Cursor.CROSSHAIR_CURSOR));
    }

    public void onInteraction(Runnable listener) {
        onInteraction = listener;
    }

    public void setInteractionGuard(BooleanSupplier guard) {
        canInteract = guard;
    }

    public void setWarnings(Map<Element, String> warnings) {
        this.warnings = Map.copyOf(warnings);
        repaint();
    }

    public void showPreview(Element requester, Element provider) {
        previewFrom = requester;
        previewTo = provider;
        repaint();
    }

    public double zoom() {
        return zoom;
    }

    public void setZoom(double newZoom) {
        zoom = Math.max(0.01, Math.min(2.5, newZoom));
        correctPanelSize();
        repaint();
    }

    public void fit(Dimension viewport) {
        Dimension size = schemaSize();
        setZoom(Math.min(1, Math.min(viewport.getWidth() / Math.max(1, size.width),
                viewport.getHeight() / Math.max(1, size.height))));
    }

    public Point schemaPoint(Point point) {
        return new Point((int) Math.round(point.x / zoom) - originX, (int) Math.round(point.y / zoom) - originY);
    }

    public Rectangle viewBounds(Rectangle bounds) {
        return new Rectangle((int) ((bounds.x + originX) * zoom), (int) ((bounds.y + originY) * zoom),
                (int) Math.ceil(bounds.width * zoom), (int) Math.ceil(bounds.height * zoom));
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        Element element = schema.getCrossingElement(schemaPoint(event.getPoint()));
        if (element == null) {
            return null;
        }
        String warning = warnings.get(element);
        return warning == null ? element.displayTitle() : element.displayTitle() + " · " + warning;
    }

    @Override
    public void mouseClicked(MouseEvent e) {
        mode.select(mode.get().mouseClicked(atSchemaPoint(e)));
    }

    @Override
    public void mouseEntered(MouseEvent e) {
    }

    @Override
    public void mouseExited(MouseEvent e) {
    }

    @Override
    public void mousePressed(MouseEvent e) {
        if (!canInteract.getAsBoolean() || (placement != null && SwingUtilities.isLeftMouseButton(e))) {
            return;
        }
        e = atSchemaPoint(e);
        var currentMode = mode.get();
        ModeSelector.SelectMode nextMode = currentMode.mousePressed(e);
        mode.select(nextMode);
        if (nextMode == ModeSelector.SelectMode.RESIZING && mode.get() != currentMode) {
            resizing = true;
            mode.get().mousePressed(e);
        }
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        resizing = false;
        if (!canInteract.getAsBoolean()) {
            return;
        }
        if (placement != null && SwingUtilities.isLeftMouseButton(e)) {
            placement.accept(schemaPoint(e.getPoint()));
        } else {
            mode.select(mode.get().mouseReleased(atSchemaPoint(e)));
        }
        correctPanelSize();
        onInteraction.run();
        repaint();
    }

    @Override
    public void mouseDragged(MouseEvent e) {
        if (placement != null || !canInteract.getAsBoolean()) {
            return;
        }
        mode.select(mode.get().mouseDragged(atSchemaPoint(e)));
        correctPanelSize();
        repaint();
    }

    @Override
    public void mouseMoved(MouseEvent e) {
        if (placement == null) {
            mode.select(mode.get().mouseMoved(atSchemaPoint(e)));
        }
    }

    private void paintGrid(Graphics2D graphics, SchemaPalette palette) {
        if (schema.useSchemaGrid()) {
            int gridGap = Math.max(1, schema.getSchemaGridGap());
            gridGap *= (int) Math.ceil(8 / (gridGap * zoom));
            Rectangle clip = graphics.getClipBounds();
            if (clip == null) {
                clip = new Rectangle(-originX, -originY,
                        (int) Math.ceil(getWidth() / zoom), (int) Math.ceil(getHeight() / zoom));
            }
            int dot = Math.max(1, (int) Math.round(1 / zoom));
            int dotPeriod = 2 * dot;
            // Keep the dot pattern aligned when only part of the canvas repaints.
            int startX = Math.floorDiv(clip.x, dotPeriod) * dotPeriod;
            int startY = Math.floorDiv(clip.y, dotPeriod) * dotPeriod;
            int right = clip.x + clip.width;
            int bottom = clip.y + clip.height;
            Stroke previousStroke = graphics.getStroke();
            graphics.setStroke(new BasicStroke(dot, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                    1, new float[]{dot}, 0));
            graphics.setColor(palette.grid);
            for (int x = Math.floorDiv(clip.x, gridGap) * gridGap; x <= right; x += gridGap) {
                graphics.drawLine(x, startY, x, bottom);
            }
            for (int y = Math.floorDiv(clip.y, gridGap) * gridGap; y <= bottom; y += gridGap) {
                graphics.drawLine(startX, y, right, y);
            }
            graphics.setStroke(previousStroke);
        }
    }

    private void correctPanelSize() {
        Dimension size = schemaSize();
        Dimension scaled = new Dimension((int) Math.ceil(size.width * zoom), (int) Math.ceil(size.height * zoom));
        if (!scaled.equals(getPreferredSize())) {
            setPreferredSize(scaled);
            revalidate();
        }
    }

    private Dimension schemaSize() {
        Rectangle bounds = new Rectangle();
        for (Element element : schema.getAllElements()) {
            bounds.add(element.getRectangle());
        }

        for (ConnectionLine line : schema.getConnectionLines()) {
            for (P p : line.getPoints()) {
                bounds.add(p.ix(), p.iy());
            }
        }

        // Keep the dragged edge under the pointer if a push extends the canvas left or up.
        if (!resizing) {
            originX = bounds.x < 0 ? 12 - bounds.x : 0;
            originY = bounds.y < 0 ? 12 - bounds.y : 0;
        }
        return bounds.isEmpty() ? new Dimension() : new Dimension(
                bounds.x + bounds.width + originX + 24, bounds.y + bounds.height + originY + 24);
    }

    private MouseEvent atSchemaPoint(MouseEvent event) {
        if (zoom == 1 && originX == 0 && originY == 0) {
            return event;
        }
        Point point = schemaPoint(event.getPoint());
        return new MouseEvent(this, event.getID(), event.getWhen(), event.getModifiersEx(),
                point.x, point.y, event.getXOnScreen(), event.getYOnScreen(), event.getClickCount(),
                event.isPopupTrigger(), event.getButton());
    }

    private void highlightProvider(Graphics2D graphics, SchemaPalette palette) {
        Rectangle bounds = previewTo.getRectangle();
        graphics.setColor(palette.selection);
        graphics.setStroke(new BasicStroke(2));
        graphics.drawRoundRect(bounds.x - 4, bounds.y - 4, bounds.width + 8, bounds.height + 8, 15, 15);
        ConnectionLine.drawPreview(graphics, previewFrom, previewTo, palette.selection);
    }

    private void drawWarning(Graphics2D graphics, Element element, String status) {
        Rectangle bounds = element.getRectangle();
        Color background = getBackground();
        boolean dark = background.getRed() < 128;
        Color warning = dark ? new Color(255, 195, 91) : new Color(145, 78, 0);
        int x = bounds.x + bounds.width - 8;
        int y = bounds.y - 7;
        boolean unknown = "Unverified".equals(status);
        graphics.setColor(background);
        graphics.fillOval(x, y, 15, 15);
        graphics.setColor(warning);
        graphics.setStroke(new BasicStroke(1.5f));
        graphics.drawOval(x, y, 15, 15);
        graphics.setFont(getFont().deriveFont(Font.BOLD, 12f));
        graphics.drawString(unknown ? "?" : "!", x + (unknown ? 4 : 5), y + 12);
    }

    public enum Tool {
        TOOL_COMPILER,
        TOOL_CPU,
        TOOL_MEMORY,
        TOOL_DEVICE,
        TOOL_CONNECTION,
        TOOL_DELETE,
        TOOL_NOTHING
    }

    public interface ToolListener {

        void toolWasUsed();
    }
}
