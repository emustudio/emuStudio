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

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Shows a schema of a computer, and changes it with the mouse.
 */
public class DrawingPanel extends JPanel implements MouseListener, MouseMotionListener {
    private final static float[] DASH = {10.0f};
    final static BasicStroke DASHED_LINE = new BasicStroke(
            1.0f,
            BasicStroke.CAP_BUTT,
            BasicStroke.JOIN_MITER,
            10.0f,
            DASH,
            0.0f);
    private final static double MIN_ZOOM = 0.01;
    private final static double MAX_ZOOM = 2.5;
    private final static int MIN_GRID_GAP = 8;
    private final static int MARGIN = 24;
    private final static int BADGE_SIZE = 15;
    private final static Stroke BADGE_STROKE = new BasicStroke(1.5f);
    private final static Font BADGE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private final List<ToolListener> toolListeners = new ArrayList<>();
    private final List<Consumer<Element>> elementOpenListeners = new ArrayList<>();
    private final List<Consumer<ConnectionLine>> lineOpenListeners = new ArrayList<>();
    private final ModeSelector mode;
    private final DrawingModel drawingModel = new DrawingModel();
    private final Schema schema;
    private double zoom = 1;
    private int originX;
    private int originY;
    private boolean dragging;
    private Consumer<Point> placement;
    private BooleanSupplier canInteract = () -> true;
    private Runnable onInteraction = () -> {
    };

    public DrawingPanel(Schema schema) {
        this.schema = Objects.requireNonNull(schema);

        mode = new ModeSelector(this, drawingModel);
        mode.select(ModeSelector.SelectMode.MOVING);

        setDoubleBuffered(true);
        setOpaque(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        addMouseListener(this);
        addMouseMotionListener(this);
    }

    @Override
    public void updateUI() {
        super.updateUI();
        setBackground(SchemaPalette.current().background);
    }

    public void addToolListener(ToolListener listener) {
        toolListeners.add(listener);
    }

    /**
     * Adds a listener which is called when the user double-clicks an element.
     *
     * @param listener listener
     */
    public void addElementOpenListener(Consumer<Element> listener) {
        elementOpenListeners.add(listener);
    }

    /**
     * Adds a listener which is called when the user double-clicks a connection line.
     *
     * @param listener listener
     */
    public void addLineOpenListener(Consumer<ConnectionLine> listener) {
        lineOpenListeners.add(listener);
    }

    void fireToolWasUsed() {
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
        schema.measure(graphics);
        correctPanelSize();
        graphics.scale(zoom, zoom);
        graphics.translate(originX, originY);
        paintGrid(graphics);
        schema.draw(graphics, false);
        mode.get().drawTemporaryGraphics(graphics);
        schema.getProblems().keySet().forEach(element -> paintBadge(graphics, element));
        graphics.dispose();
    }

    private void paintBadge(Graphics2D graphics, Element element) {
        SchemaPalette palette = SchemaPalette.current();
        Rectangle badge = badgeOf(element);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setColor(palette.background);
        graphics.fillOval(badge.x, badge.y, badge.width, badge.height);
        graphics.setColor(palette.warning);
        graphics.setStroke(BADGE_STROKE);
        graphics.drawOval(badge.x, badge.y, badge.width, badge.height);
        graphics.setFont(BADGE_FONT);
        FontMetrics metrics = graphics.getFontMetrics();
        graphics.drawString(
                "!", badge.x + (badge.width - metrics.stringWidth("!")) / 2 + 1,
                badge.y + (badge.height - metrics.getHeight()) / 2 + metrics.getAscent()
        );
    }

    private static Rectangle badgeOf(Element element) {
        Rectangle bounds = element.getRectangle();
        return new Rectangle(bounds.x + bounds.width - 8, bounds.y - 7, BADGE_SIZE, BADGE_SIZE);
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        Point point = schemaPoint(event.getPoint());
        return schema.getProblems().entrySet().stream()
                .filter(entry -> entry.getKey().getRectangle().contains(point) || badgeOf(entry.getKey()).contains(point))
                .findFirst()
                .map(entry -> "<html><b>" + escape(entry.getKey().getTitle()) + "</b><ul>" + entry.getValue().stream()
                        .map(problem -> "<li>" + escape(problem) + "</li>")
                        .collect(Collectors.joining()) + "</ul></html>")
                .or(() -> Optional.ofNullable(schema.getCrossingElement(point)).map(Element::getTitle))
                .orElse(null);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public Schema getSchema() {
        return schema;
    }

    public void cancelDrawing() {
        dragging = false;
        drawingModel.clear();
    }

    public void setTool(Tool tool) {
        placement = null;
        cancelDrawing();

        drawingModel.drawTool = tool;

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

    /**
     * Lets the user choose a place for a new element.
     *
     * @param placement called with the chosen point of the schema; null to stop choosing
     */
    public void setPlacement(Consumer<Point> placement) {
        setTool(Tool.TOOL_NOTHING);
        this.placement = placement;
        setCursor(Cursor.getPredefinedCursor(placement == null ? Cursor.DEFAULT_CURSOR : Cursor.CROSSHAIR_CURSOR));
    }

    /**
     * @param listener called after each use of the mouse which could change the schema or the selection
     */
    public void onInteraction(Runnable listener) {
        onInteraction = Objects.requireNonNull(listener);
    }

    /**
     * @param guard says whether the mouse can change the schema or the selection now
     */
    public void setInteractionGuard(BooleanSupplier guard) {
        canInteract = Objects.requireNonNull(guard);
    }

    public double getZoom() {
        return zoom;
    }

    public void setZoom(double zoom) {
        this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
        correctPanelSize();
        repaint();
    }

    /**
     * Makes the schema smaller if it is needed for showing all of it.
     *
     * @param viewport size of the visible area
     */
    public void fit(Dimension viewport) {
        Graphics2D graphics = (Graphics2D) getGraphics();
        if (graphics != null) {
            schema.measure(graphics);
            graphics.dispose();
        }
        Dimension size = schemaSize();
        setZoom(Math.min(1, Math.min(
                viewport.getWidth() / Math.max(1, size.width), viewport.getHeight() / Math.max(1, size.height)
        )));
    }

    /**
     * @param point point of this panel
     * @return point of the schema
     */
    public Point schemaPoint(Point point) {
        return new Point((int) Math.round(point.x / zoom) - originX, (int) Math.round(point.y / zoom) - originY);
    }

    @Override
    public void mouseClicked(MouseEvent e) {
        if (placement != null) {
            return;
        }
        MouseEvent event = atSchemaPoint(e);
        mode.select(mode.get().mouseClicked(event));
        if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() == 2 && drawingModel.drawTool == Tool.TOOL_NOTHING
                && canInteract.getAsBoolean()) {
            Element element = schema.getCrossingElement(event.getPoint());
            if (element != null) {
                elementOpenListeners.forEach(listener -> listener.accept(element));
            } else {
                ConnectionLine line = schema.findCrossingLine(event.getPoint());
                if (line != null) {
                    lineOpenListeners.forEach(listener -> listener.accept(line));
                }
            }
        }
    }

    @Override
    public void mouseEntered(MouseEvent e) {
    }

    @Override
    public void mouseExited(MouseEvent e) {
    }

    @Override
    public void mousePressed(MouseEvent e) {
        if (canInteract.getAsBoolean() && (placement == null || !SwingUtilities.isLeftMouseButton(e))) {
            mode.select(mode.get().mousePressed(atSchemaPoint(e)));
        }
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        dragging = false;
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
        dragging = true;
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

    private void paintGrid(Graphics2D graphics) {
        if (schema.useSchemaGrid()) {
            int gridGap = Math.max(1, schema.getSchemaGridGap());
            gridGap *= (int) Math.ceil(MIN_GRID_GAP / (gridGap * zoom));
            Rectangle clip = graphics.getClipBounds();
            if (clip == null) {
                clip = new Rectangle(-originX, -originY,
                        (int) Math.ceil(getWidth() / zoom), (int) Math.ceil(getHeight() / zoom));
            }
            int dot = Math.max(1, (int) Math.round(1 / zoom));
            int dotPeriod = 2 * dot;
            // keep the dot pattern aligned when only part of the canvas repaints.
            int startX = Math.floorDiv(clip.x, dotPeriod) * dotPeriod;
            int startY = Math.floorDiv(clip.y, dotPeriod) * dotPeriod;
            int right = clip.x + clip.width;
            int bottom = clip.y + clip.height;
            Stroke previousStroke = graphics.getStroke();
            graphics.setStroke(new BasicStroke(dot, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                    1, new float[]{dot}, 0));
            graphics.setColor(SchemaPalette.current().grid);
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

        // keep the canvas still under the pointer while something is dragged
        if (!dragging) {
            originX = bounds.x < 0 ? MARGIN / 2 - bounds.x : 0;
            originY = bounds.y < 0 ? MARGIN / 2 - bounds.y : 0;
        }
        return bounds.isEmpty() ? new Dimension() : new Dimension(
                bounds.x + bounds.width + originX + MARGIN, bounds.y + bounds.height + originY + MARGIN);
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

    public enum Tool {
        TOOL_CONNECTION,
        TOOL_DELETE,
        TOOL_NOTHING
    }

    public interface ToolListener {

        void toolWasUsed();
    }
}
