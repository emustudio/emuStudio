/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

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

import net.emustudio.application.gui.P;
import net.emustudio.application.gui.schema.elements.ConnectionLine;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.gui.schema.mode.ModeSelector;
import net.emustudio.emulib.plugin.PluginDescriptor;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class DrawingPanel extends JPanel implements MouseListener, MouseMotionListener {
    private final static float[] DASH = {10.0f};
    public final static BasicStroke DASHED_LINE = new BasicStroke(
            1.0f,
            BasicStroke.CAP_BUTT,
            BasicStroke.JOIN_MITER,
            10.0f,
            DASH,
            0.0f);
    private final static float[] DOT = {1.0f};
    private final static BasicStroke DOTTED_LINE = new BasicStroke(
            1.0f,
            BasicStroke.CAP_BUTT,
            BasicStroke.JOIN_MITER,
            1.0f,
            DOT,
            0.0f);
    private final static int BADGE_SIZE = 16;
    private final static Color BADGE_COLOR = new Color(0xE8A317);
    private final static Font BADGE_FONT = new Font(Font.DIALOG, Font.BOLD, 12);
    private final Color gridColor = new Color(0xDDDDDD);
    private final List<ToolListener> toolListeners = new ArrayList<>();
    private final List<Consumer<Element>> elementOpenListeners = new ArrayList<>();
    private final List<Consumer<ConnectionLine>> lineOpenListeners = new ArrayList<>();
    private final ModeSelector mode;
    private final DrawingModel drawingModel = new DrawingModel();
    private final Schema schema;
    public DrawingPanel(Schema schema) {
        this.schema = Objects.requireNonNull(schema);

        mode = new ModeSelector(this, drawingModel);
        mode.select(ModeSelector.SelectMode.MOVING);

        setBackground(Color.WHITE);
        setDoubleBuffered(true);
        setOpaque(true);
        ToolTipManager.sharedInstance().registerComponent(this);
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
        Graphics2D graphics = (Graphics2D) g;

        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);

        paintGrid(graphics);
        for (Element elem : schema.getAllElements()) {
            elem.measure(graphics);
        }
        for (ConnectionLine line : schema.getConnectionLines()) {
            line.draw(graphics, false);
        }
        for (Element elem : schema.getAllElements()) {
            elem.draw(graphics);
        }
        schema.getProblems().keySet().forEach(element -> paintBadge(graphics, element));
        mode.get().drawTemporaryGraphics(graphics);
    }

    private void paintBadge(Graphics2D graphics, Element element) {
        Rectangle bounds = element.getRectangle();
        int x = bounds.x + bounds.width - BADGE_SIZE / 2;
        int y = bounds.y - BADGE_SIZE / 2;

        Object antialiasing = graphics.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setColor(BADGE_COLOR);
        graphics.fillOval(x, y, BADGE_SIZE, BADGE_SIZE);
        graphics.setColor(Color.WHITE);
        graphics.setFont(BADGE_FONT);
        FontMetrics metrics = graphics.getFontMetrics();
        graphics.drawString(
                "!", x + (BADGE_SIZE - metrics.stringWidth("!")) / 2,
                y + (BADGE_SIZE - metrics.getHeight()) / 2 + metrics.getAscent()
        );
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, antialiasing);
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        Map<Element, List<String>> problems = schema.getProblems();
        return problems.entrySet().stream()
                .filter(entry -> badgeOrElementContains(entry.getKey(), event.getPoint()))
                .findFirst()
                .map(entry -> "<html><b>" + escape(entry.getKey().getPluginName()) + "</b><ul>" + entry.getValue().stream()
                        .map(problem -> "<li>" + escape(problem) + "</li>")
                        .collect(Collectors.joining()) + "</ul></html>")
                .orElse(null);
    }

    private static boolean badgeOrElementContains(Element element, Point point) {
        Rectangle bounds = element.getRectangle();
        Rectangle badge = new Rectangle(
                bounds.x + bounds.width - BADGE_SIZE / 2, bounds.y - BADGE_SIZE / 2, BADGE_SIZE, BADGE_SIZE
        );
        return bounds.contains(point) || badge.contains(point);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public Schema getSchema() {
        return schema;
    }

    public void cancelDrawing() {
        drawingModel.clear();
    }

    public void setTool(Tool tool) {
        setTool(tool, null, null);
    }

    /**
     * @param tool       drawing tool
     * @param fileName   file name of the plugin to place, or null
     * @param descriptor descriptor of the plugin to place, or null
     */
    public void setTool(Tool tool, String fileName, PluginDescriptor descriptor) {
        drawingModel.clear();

        drawingModel.drawTool = tool;
        drawingModel.pluginFileName = fileName;
        drawingModel.pluginDescriptor = descriptor;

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

    @Override
    public void mouseClicked(MouseEvent e) {
        mode.select(mode.get().mouseClicked(e));
        if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() == 2 && drawingModel.drawTool == Tool.TOOL_NOTHING) {
            Element element = schema.getCrossingElement(e.getPoint());
            if (element != null) {
                elementOpenListeners.forEach(listener -> listener.accept(element));
            } else {
                ConnectionLine line = schema.findCrossingLine(e.getPoint());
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
        mode.select(mode.get().mousePressed(e));
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        mode.select(mode.get().mouseReleased(e));
        correctPanelSize();
        repaint();
    }

    @Override
    public void mouseDragged(MouseEvent e) {
        mode.select(mode.get().mouseDragged(e));
        correctPanelSize();
        repaint();
    }

    @Override
    public void mouseMoved(MouseEvent e) {
        mode.select(mode.get().mouseMoved(e));
    }

    private void paintGrid(Graphics2D graphics) {
        if (schema.useSchemaGrid()) {
            int gridGap = schema.getSchemaGridGap();
            graphics.setColor(gridColor);
            graphics.setStroke(DOTTED_LINE);

            for (int x = 0; x < getWidth(); x += gridGap) {
                graphics.drawLine(x, 0, x, getHeight());
            }
            for (int y = 0; y < getHeight(); y += gridGap) {
                graphics.drawLine(0, y, getWidth(), y);
            }
        }
    }

    private void correctPanelSize() {
        Dimension convexHull = new Dimension(0, 0);

        convexHull.width = 0;
        convexHull.height = 0;
        for (Element element : schema.getAllElements()) {
            Rectangle rect = element.getRectangle();

            int leftAndWidth = rect.x + rect.width;
            if (leftAndWidth > convexHull.width) {
                convexHull.width = leftAndWidth;
            }

            int topAndHeight = rect.y + rect.height;
            if (topAndHeight > convexHull.height) {
                convexHull.height = topAndHeight;
            }
        }

        for (ConnectionLine line : schema.getConnectionLines()) {
            for (P p : line.getPoints()) {
                if (p.x > convexHull.width) {
                    convexHull.width = p.ix();
                }
                if (p.y > convexHull.height) {
                    convexHull.height = p.iy();
                }
            }
        }

        if (convexHull.width != 0 && convexHull.height != 0) {
            this.setPreferredSize(convexHull);
            this.revalidate();
        }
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
