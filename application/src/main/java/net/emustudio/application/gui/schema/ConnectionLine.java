/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.plugin.ContextDescriptor;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A line representing a plugin connection in the computer schema.
 * <p>
 * The line can connect two and only two different elements.
 */
public class ConnectionLine {
    private final static int ARROW_LENGTH = 9;
    private final static int SELECTION_TOLERANCE = 5;

    private final static BasicStroke LINE_STROKE = new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private final static Font PORT_FONT = new Font(Font.DIALOG, Font.PLAIN, 11);

    private final List<P> points;
    private boolean bidirectional;
    private Element elementFrom;
    private Element elementTo;
    private boolean selected = false;
    private String fromPort = ContextDescriptor.DEFAULT_ID;
    private String toPort = ContextDescriptor.DEFAULT_ID;
    private String fromPortProblem;
    private String toPortProblem;

    public ConnectionLine(Element from, Element to, List<P> points, boolean bidirectional) {
        this.elementFrom = Objects.requireNonNull(from);
        this.elementTo = Objects.requireNonNull(to);
        this.points = new ArrayList<>(Objects.requireNonNull(points));
        this.bidirectional = bidirectional;
    }

    public static void drawSketch(Graphics2D g, Element from, Element to, P cursor, List<P> waypoints) {
        if (to == null && cursor == null && waypoints.isEmpty()) {
            return;
        }

        Rectangle target;
        if (to == null) {
            P end = cursor == null ? waypoints.get(waypoints.size() - 1) : cursor;
            Point point = LineRoute.visiblePoint(end);
            target = new Rectangle(point.x, point.y, 0, 0);
        } else {
            target = to.getRectangle();
        }
        SchemaPalette palette = SchemaPalette.current();
        Graphics2D sketch = (Graphics2D) g.create();
        try {
            sketch.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            sketch.setStroke(LINE_STROKE);
            sketch.setColor(palette.selection);
            sketch.draw(LineRoute.between(from.getRectangle(), target, waypoints).path());
            for (P waypoint : waypoints) {
                drawHandle(sketch, LineRoute.visiblePoint(waypoint));
            }
        } finally {
            sketch.dispose();
        }
    }

    /**
     * Draws a highlight around the given point.
     *
     * @param point the center of the circle
     * @param g     Graphics2D object
     */
    public static void highlightPoint(P point, Graphics2D g) {
        int xx = point.ix();
        int yy = point.iy();
        SchemaPalette palette = SchemaPalette.current();
        g.setColor(palette.background);
        g.setStroke(LINE_STROKE);
        g.fillOval(xx - SELECTION_TOLERANCE - 2, yy - SELECTION_TOLERANCE - 2, (SELECTION_TOLERANCE + 2) * 2, (SELECTION_TOLERANCE + 2) * 2);
        g.setColor(palette.label);
        g.drawOval(xx - SELECTION_TOLERANCE, yy - SELECTION_TOLERANCE, SELECTION_TOLERANCE * 2, SELECTION_TOLERANCE * 2);

    }

    private static void drawArrow(Graphics2D g, Point tip, Point next) {
        int length = Math.min(ARROW_LENGTH, (int) tip.distance(next));
        int halfWidth = Math.min(4, length / 2);
        int dx = Integer.compare(next.x, tip.x);
        int dy = Integer.compare(next.y, tip.y);
        int baseX = tip.x + length * dx;
        int baseY = tip.y + length * dy;
        g.fillPolygon(
                new int[]{tip.x, baseX - halfWidth * dy, baseX + halfWidth * dy},
                new int[]{tip.y, baseY + halfWidth * dx, baseY - halfWidth * dx}, 3);
    }

    private static void drawHandle(Graphics2D g, Point point) {
        g.fillOval(point.x - 3, point.y - 3, 6, 6);
    }

    private LineRoute route() {
        return LineRoute.between(elementFrom.getRectangle(), elementTo.getRectangle(), points);
    }

    public boolean isAreaCrossing(Point selectionStart, Point selectionEnd) {
        return route().crosses(selectionStart, selectionEnd);
    }

    /**
     * Get the selection status.
     *
     * @return true if the line is selected, false otherwise.
     */
    public boolean isSelected() {
        return selected;
    }

    /**
     * Select or deselect this line.
     *
     * @param selected true if the line should be selected, false otherwise
     */
    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    /**
     * Draws this connection line.
     *
     * @param g       Graphics2D object, where to draw the line
     * @param preview whether to hide the connection handles
     */
    public void draw(Graphics2D g, boolean preview) {
        SchemaPalette palette = SchemaPalette.current();
        LineRoute route = route();
        List<Point> vertices = route.vertices;
        Color lineColor = selected && !preview ? palette.selection : palette.connection;
        Stroke stroke = g.getStroke();
        g.setStroke(LINE_STROKE);
        g.setColor(lineColor);
        g.draw(route.path());

        int last = vertices.size() - 1;
        if (last > 0) {
            if (bidirectional) {
                drawArrow(g, vertices.get(0), vertices.get(1));
            }
            drawArrow(g, vertices.get(last), vertices.get(last - 1));
        }
        if (!preview && selected) {
            g.setColor(palette.selection);
            points.forEach(point -> drawHandle(g, LineRoute.visiblePoint(point)));
        }
        g.setStroke(stroke);
    }

    /**
     * Draws the context IDs which are not default. Draw them after the elements, which could hide them.
     *
     * @param g       graphics
     * @param preview whether to hide the selection
     */
    public void drawPorts(Graphics2D g, boolean preview) {
        List<Point> vertices = route().vertices;
        int last = vertices.size() - 1;
        if (last > 0) {
            g.setColor(selected && !preview ? SchemaPalette.current().selection : SchemaPalette.current().connection);
            drawPort(g, fromPort, vertices.get(0), vertices.get(1));
            drawPort(g, toPort, vertices.get(last), vertices.get(last - 1));
        }
    }

    /**
     * Draws a context ID beside the line, near the element where the line ends.
     */
    private static void drawPort(Graphics2D g, String port, Point end, Point next) {
        if (ContextDescriptor.DEFAULT_ID.equals(port)) {
            return;
        }
        double length = end.distance(next);
        double dx = (next.x - end.x) / length;
        double dy = (next.y - end.y) / length;

        Font font = g.getFont();
        g.setFont(PORT_FONT);
        FontMetrics metrics = g.getFontMetrics();
        int width = metrics.stringWidth(port) + 6;
        int height = metrics.getHeight();
        double distance = ARROW_LENGTH + 4 + Math.abs(dx) * width / 2.0 + Math.abs(dy) * height / 2.0;
        double side = Math.abs(dy) * width / 2.0 + Math.abs(dx) * height / 2.0 + 3;
        int centerX = (int) Math.round(end.x + dx * distance - dy * side);
        int centerY = (int) Math.round(end.y + dy * distance + dx * side);
        int left = centerX - width / 2;
        int top = centerY - height / 2;

        Color color = g.getColor();
        g.setColor(SchemaPalette.current().portBackground);
        g.fillRoundRect(left, top, width, height, 6, 6);
        g.setColor(color);
        g.drawString(port, left + 3, top + metrics.getAscent());
        g.setFont(font);
    }

    /**
     * Adds a middle-point to this line.
     *
     * @param before index of the point before that a new point will be added
     * @param point  the point that will be added
     */
    public void addPoint(int before, P point) {
        points.add(before, point);
    }

    /**
     * Removes a middle-point if exists.
     *
     * @param p the point that will be removed
     */
    public void removePoint(P p) {
        points.remove(p);
    }

    /**
     * Get all middle-points within this line.
     *
     * @return list of all middle-points
     */
    public List<P> getPoints() {
        return points;
    }

    /**
     * Test if given point is included within this line (with some tolerance).
     * If it is, return the original Point object, null otherwise.
     *
     * @param clickPoint Point to test
     * @return original point object of the line, null if the test point is not included
     */
    public P findPoint(Point clickPoint) {
        for (P point : points) {
            Point visible = LineRoute.visiblePoint(point);
            if (visible.distance(clickPoint) <= SELECTION_TOLERANCE) {
                return point;
            }
        }
        return null;
    }

    /**
     * Moves specific line point to a new location.
     * <p>
     * If the point is not found, nothing is done.
     *
     * @param originalPoint the point that will be moved
     * @param newLocation   new location of the point
     */
    public void movePoint(P originalPoint, P newLocation) {
        int i = points.indexOf(originalPoint);
        if (i != -1) {
            points.get(i).move(newLocation);
        }
    }

    /**
     * Moves all points of this line to a new location. The new location is
     * computed as: old + diff.
     *
     * @param diffX The X difference between new and old location
     * @param diffY The Y difference between new and old location
     */
    public void moveAllPoints(int diffX, int diffY, Function<P, P> searchGridPoint) {
        for (P point : points) {
            P movedPoint = searchGridPoint.apply(point.diff(diffX, diffY));
            point.move(movedPoint);
        }
    }

    /**
     * Checks, whether this line is connected (from any side) to the specific
     * element.
     *
     * @param e element to what the connection is checked
     * @return true, if the line is connected to the element; false otherwise
     */
    public boolean containsElement(Element e) {
        return elementFrom == e || elementTo == e;
    }

    public Element getFrom() {
        return elementFrom;
    }

    public Element getTo() {
        return elementTo;
    }

    public boolean isBidirectional() {
        return bidirectional;
    }

    public void setBidirectional(boolean bidirectional) {
        this.bidirectional = bidirectional;
    }

    /**
     * @return context ID at the "from" end
     */
    public String getFromPort() {
        return fromPort;
    }

    /**
     * @return context ID at the "to" end
     */
    public String getToPort() {
        return toPort;
    }

    /**
     * Sets the context IDs at the ends of this line.
     *
     * @param fromPort context ID at the "from" end
     * @param toPort   context ID at the "to" end
     * @throws IllegalArgumentException if an ID is not valid, see {@link PluginConnection#requireValidId(String)}
     */
    public void setPorts(String fromPort, String toPort) {
        PluginConnection.requireValidId(fromPort);
        PluginConnection.requireValidId(toPort);
        this.fromPort = fromPort;
        this.toPort = toPort;
        this.fromPortProblem = null;
        this.toPortProblem = null;
    }

    /**
     * Sets the context IDs of a saved connection. An ID that cannot be read is replaced by the default ID, and the
     * reason is kept until the IDs are set again.
     *
     * @param connection saved connection
     */
    public void loadPorts(PluginConnection connection) {
        try {
            fromPort = connection.getFromPort();
            fromPortProblem = null;
        } catch (IllegalArgumentException e) {
            fromPort = ContextDescriptor.DEFAULT_ID;
            fromPortProblem = e.getMessage();
        }
        try {
            toPort = connection.getToPort();
            toPortProblem = null;
        } catch (IllegalArgumentException e) {
            toPort = ContextDescriptor.DEFAULT_ID;
            toPortProblem = e.getMessage();
        }
    }

    /**
     * @return why the ID at the "from" end was replaced by the default ID, if it was
     */
    public Optional<String> getFromPortProblem() {
        return Optional.ofNullable(fromPortProblem);
    }

    /**
     * @return why the ID at the "to" end was replaced by the default ID, if it was
     */
    public Optional<String> getToPortProblem() {
        return Optional.ofNullable(toPortProblem);
    }

    /**
     * If the line is connected (from any side) to the first element, then
     * this method will replace it with new element.
     *
     * @param origin      first, origin element
     * @param replacement replacement for the first element
     */
    public void replaceElement(Element origin, Element replacement) {
        if (this.elementFrom == origin) {
            this.elementFrom = replacement;
        }
        if (this.elementTo == origin) {
            this.elementTo = replacement;
        }
    }

    /**
     * Method determines whether point[x,y] crosses with this line.
     * <p>
     * If yes, return index of a nearest cross point. If new point is
     * going to be added, it should be added to replace returned point index.
     *
     * @param clickPoint point that is checked
     * @return 0 - if line doesn't contain any point, but point[x,y] is crossing the
     * line; or if point[x,y] crosses the line near the beginning of it
     * <p>
     * -1 - if point[x,y] doesn't cross the line at all
     * <p>
     * points count - if point crosses line after last point, or before ending point of the line.
     * <p>
     * Nearest point index of the line that the point crosses otherwise.
     */
    public int findCrossingPoint(Point clickPoint) {
        return (clickPoint == null) ? -1 : route().insertionIndex(clickPoint, SELECTION_TOLERANCE);
    }

    /**
     * @param clickPoint point
     * @return distance of the point from this line; infinity if it is not near
     */
    public double distanceTo(Point clickPoint) {
        double distance = route().distanceTo(clickPoint);
        return distance <= SELECTION_TOLERANCE ? distance : Double.POSITIVE_INFINITY;
    }

    public PluginConnection toPluginConnection() {
        List<SchemaPoint> schemaPoints = points.stream().map(P::toSchemaPoint).collect(Collectors.toList());

        return PluginConnection.create(
                elementFrom.getPluginId(),
                elementTo.getPluginId(),
                bidirectional,
                schemaPoints,
                fromPort,
                toPort
        );
    }
}
