/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.elements;

import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPalette;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.application.settings.SchemaPoint;

import java.awt.*;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A line representing a plugin connection in the computer schema.
 * <p>
 * The line can connect two and only two different elements.
 */
public class ConnectionLine {
    private final static int ARROW_LENGTH = 9;
    private final static int CORNER_RADIUS = 7;
    private final static int SELECTION_TOLERANCE = 5;

    private final static BasicStroke thickLine = new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private final List<P> points;
    private String fromPort;
    private String toPort;
    private boolean bidirectional;
    private Element elementFrom;
    private Element elementTo;
    private boolean selected = false;


    public ConnectionLine(Element from, Element to, List<P> points, boolean bidirectional) {
        this(from, to, points, bidirectional, ContextPool.DEFAULT_PORT, ContextPool.DEFAULT_PORT);
    }

    public ConnectionLine(Element from, Element to, List<P> points, boolean bidirectional,
                          String fromPort, String toPort) {
        this.elementFrom = Objects.requireNonNull(from);
        this.elementTo = Objects.requireNonNull(to);
        this.points = new ArrayList<>(Objects.requireNonNull(points));
        this.bidirectional = bidirectional;
        setPorts(fromPort, toPort);
    }

    private static P intersection(P l1s, P l1e, P l2s, P l2e) {
        double div;
        double p_x, p_y;

        div = (l1s.x - l1e.x) * (l2s.y - l2e.y) - (l1s.y - l1e.y) * (l2s.x - l2e.x);

        // there is no intersection - lines are parallel
        if (div == 0) {
            return null;
        }

        p_x = ((l1s.x * l1e.y - l1s.y * l1e.x) * (l2s.x - l2e.x) - (l1s.x - l1e.x) * (l2s.x * l2e.y - l2s.y * l2e.x)) / div;
        p_y = ((l1s.x * l1e.y - l1s.y * l1e.x) * (l2s.y - l2e.y) - (l1s.y - l1e.y) * (l2s.x * l2e.y - l2s.y * l2e.x)) / div;

        return P.of(p_x, p_y);
    }

    /**
     * Determine if given point crosses given area.
     *
     * @param selectionStart Left-top point of the area
     * @param selectionEnd   Bottom-right point of the area
     * @param point          The point
     * @return true if the area covers the point, false otherwise
     */
    public static boolean isAreaCrossingPoint(Point selectionStart, Point selectionEnd, Point point) {
        return P.of(point).isInRectangle(selectionStart, selectionEnd);
    }

    private static double dot(P v0, P v1) {
        return (v0.x * v1.x) + (v0.y * v1.y);
    }

    private static boolean inTriangle(P point, P pa, P pb, P pc) {
        // Compute vectors
        P v0 = pc.minus(pa);
        P v1 = pb.minus(pa);
        P v2 = point.minus(pa);

        // Compute dot products
        double dot00 = dot(v0, v0);
        double dot01 = dot(v0, v1);
        double dot02 = dot(v0, v2);
        double dot11 = dot(v1, v1);
        double dot12 = dot(v1, v2);

        // Compute barycentric coordinates
        double invDenom = 1 / (dot00 * dot11 - dot01 * dot01);
        double u = (dot11 * dot02 - dot01 * dot12) * invDenom;
        double v = (dot00 * dot12 - dot01 * dot02) * invDenom;

        // Check if point is in triangle
        return (u >= 0) && (v >= 0) && (u + v < 1);
    }

    /**
     * Determine whether a line segment P1P2 crosses a triangle ABC.
     *
     * @param lineStart start point of the line segment
     * @param lineEnd   end point of the line segment
     * @param pa        first point of the triangle
     * @param pb        second point of the triangle
     * @param pc        third point of the triangle
     * @return true if the line segment crosses the triangle; false otherwise
     */
    private static boolean inTriangle(P lineStart, P lineEnd, P pa, P pb, P pc) {
        double a = lineEnd.y - lineStart.y;
        double b = lineStart.x - lineEnd.x;
        double c = -a * lineStart.x - b * lineStart.y; // general line equation

        double result = a * pa.x + b * pa.y + c;
        int sign = Integer.signum((int) result);

        result = a * pb.x + b * pb.y + c;
        boolean is = isCrossing(sign, result);
        if (!is) {
            result = a * pc.x + b * pc.y + c;
            is = isCrossing(sign, result);
        }

        if (is) {
            // now we know that line is crossing the triangle.
            // we must check if the line segment crosses the triangle

            // A point is always left-top, B is always right, C is always under A
            return (Math.min(lineStart.y, lineEnd.y) <= pc.y) && (Math.max(lineStart.y, lineEnd.y) >= pa.y)
                    && (Math.min(lineStart.x, lineEnd.x) <= pb.x) && (Math.max(lineStart.x, lineEnd.x) >= pa.x);
        } else {
            // last check if the line segment lies inside the triangle and does not cross it
            return inTriangle(lineStart, pa, pb, pc) && inTriangle(lineEnd, pa, pb, pc);
        }

    }

    private static boolean isCrossing(int sign, double result) {
        if ((result > 0) && (sign != 1)) {
            return true;
        } else if ((result == 0) && (sign != 0)) {
            return true;
        } else return (result < 0) && (sign != -1);
    }

    private static boolean checkValidIntersection(P v0, P v1, P v2, P v3, P lineStart, P lineEnd, P intersection) {
        if (intersection != null) {
            if ((intersection.x < v0.x) || (intersection.x > v2.x)
                    || (intersection.y < v0.y) || (intersection.y > v2.y)) {
                intersection = null;
            } else if (intersection.x < Math.min(lineStart.x, lineEnd.x)
                    || (intersection.x > Math.max(lineStart.x, lineEnd.x))
                    || (intersection.y < Math.min(lineStart.y, lineEnd.y))
                    || (intersection.y > Math.max(lineStart.y, lineEnd.y))) {
                intersection = null;
            }
        }
        if (intersection == null) {
            // possible crossing (or overlay) can be on triangle (v0, v2, v3)
            if (inTriangle(lineStart, lineEnd, v0, v2, v3)) {
                return true;
            }
            // possible crossing (or overlay) can be on triangle (v0, v1, v2)
            return inTriangle(lineStart, lineEnd, v0, v1, v2);
        } else {
            return true;
        }
    }

    /**
     * Determines whether a selection area crosses or overlays a line segment.
     * <p>
     * If at least one intersection is found, then true is returned.
     *
     * @param lineStart      Start point of the line segment
     * @param lineEnd        End point of the line segment
     * @param selectionStart the selection start point
     * @param selectionEnd   the selection end point
     * @return true if the line segment is crossing the selection area; false otherwise
     */
    public static boolean isAreaCrossing(Point lineStart, Point lineEnd, Point selectionStart, Point selectionEnd) {
        P v1 = P.of(selectionEnd.x, selectionStart.y);
        P v3 = P.of(selectionStart.x, selectionEnd.y);

        P pselectionStart = P.of(selectionStart);
        P pselectionEnd = P.of(selectionEnd);
        P plineEnd = P.of(lineEnd);
        P plineStart = P.of(lineStart);

        P intersection = intersection(pselectionStart, pselectionEnd, plineStart, plineEnd);
        return checkValidIntersection(pselectionStart, v1, pselectionEnd, v3, plineStart, plineEnd, intersection);
    }

    public static void drawSketch(Graphics2D g, Element from, Element to, P cursor, List<P> waypoints) {
        if (to == null && cursor == null && waypoints.isEmpty()) {
            return;
        }

        Rectangle target;
        if (to == null) {
            P end = cursor == null ? waypoints.get(waypoints.size() - 1) : cursor;
            Point point = visiblePoint(end);
            target = new Rectangle(point.x, point.y, 0, 0);
        } else {
            target = to.getRectangle();
        }
        SchemaPalette palette = SchemaPalette.current();
        Graphics2D sketch = (Graphics2D) g.create();
        try {
            sketch.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            sketch.setStroke(thickLine);
            sketch.setColor(palette.connectionSketch);
            sketch.draw(route(from.getRectangle(), target, waypoints).path());
            for (P waypoint : waypoints) {
                drawHandle(sketch, visiblePoint(waypoint));
            }
        } finally {
            sketch.dispose();
        }
    }

    public static void drawPreview(Graphics2D graphics, Element from, Element to, Color color) {
        Route route = route(from.getRectangle(), to.getRectangle(), List.of());
        Graphics2D preview = (Graphics2D) graphics.create();
        try {
            preview.setColor(color);
            preview.setStroke(new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                    1, new float[]{6, 5}, 0));
            preview.draw(route.path());
            int last = route.vertices.size() - 1;
            if (last > 0) {
                drawArrow(preview, route.vertices.get(last), route.vertices.get(last - 1));
            }
        } finally {
            preview.dispose();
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
        g.setStroke(thickLine);
        g.fillOval(xx - SELECTION_TOLERANCE - 2, yy - SELECTION_TOLERANCE - 2, (SELECTION_TOLERANCE + 2) * 2, (SELECTION_TOLERANCE + 2) * 2);
        g.setColor(palette.label);
        g.drawOval(xx - SELECTION_TOLERANCE, yy - SELECTION_TOLERANCE, SELECTION_TOLERANCE * 2, SELECTION_TOLERANCE * 2);

    }

    private static Point visiblePoint(P point) {
        return new Point(Math.max(Schema.MIN_LEFT_MARGIN, point.ix()), Math.max(Schema.MIN_TOP_MARGIN, point.iy()));
    }

    private Route route() {
        return route(elementFrom.getRectangle(), elementTo.getRectangle(), points);
    }

    private static Route route(Rectangle from, Rectangle to, List<P> waypoints) {
        int first = 0;
        int last = waypoints.size() - 1;
        // A moved or resized block may cover waypoints. Keep them in the config.
        while (first <= last && from.contains(visiblePoint(waypoints.get(first)))) {
            first++;
        }
        while (last >= first && to.contains(visiblePoint(waypoints.get(last)))) {
            last--;
        }
        if (first > last) {
            return directRoute(from, to, first);
        }

        Point firstPoint = visiblePoint(waypoints.get(first));
        Point lastPoint = visiblePoint(waypoints.get(last));
        Anchor start = Anchor.toward(from, firstPoint);
        Anchor end = Anchor.toward(to, lastPoint);
        Route route = new Route(start.point);
        route.connect(firstPoint, start.horizontal, first);
        for (int i = first + 1; i <= last; i++) {
            route.connect(visiblePoint(waypoints.get(i)), true, i);
        }
        route.connect(end.point, !end.horizontal, last + 1);
        return route;
    }

    private static Route directRoute(Rectangle from, Rectangle to, int insertionIndex) {
        Point start = new Point((int) from.getCenterX(), (int) from.getCenterY());
        Point end = new Point((int) to.getCenterX(), (int) to.getCenterY());
        int gapX = Math.max(to.x - (from.x + from.width), from.x - (to.x + to.width));
        int gapY = Math.max(to.y - (from.y + from.height), from.y - (to.y + to.height));
        if (gapX <= 0 && gapY <= 0) {
            return new Route(start);
        }

        boolean horizontal = gapX >= gapY;
        if (horizontal) {
            start.x = end.x > start.x ? from.x + from.width : from.x;
            end.x = start.x > end.x ? to.x + to.width : to.x;
        } else {
            start.y = end.y > start.y ? from.y + from.height : from.y;
            end.y = start.y > end.y ? to.y + to.height : to.y;
        }

        Route route = new Route(start);
        if (horizontal && start.y != end.y) {
            int middle = (start.x + end.x) / 2;
            route.lineTo(new Point(middle, start.y), insertionIndex);
            route.lineTo(new Point(middle, end.y), insertionIndex);
        } else if (!horizontal && start.x != end.x) {
            int middle = (start.y + end.y) / 2;
            route.lineTo(new Point(start.x, middle), insertionIndex);
            route.lineTo(new Point(end.x, middle), insertionIndex);
        }
        route.lineTo(end, insertionIndex);
        return route;
    }

    private static final class Anchor {
        final Point point;
        final boolean horizontal;

        Anchor(Point point, boolean horizontal) {
            this.point = point;
            this.horizontal = horizontal;
        }

        static Anchor toward(Rectangle bounds, Point target) {
            int centerX = (int) bounds.getCenterX();
            int centerY = (int) bounds.getCenterY();
            int gapX = Math.abs(target.x - centerX) - bounds.width / 2;
            int gapY = Math.abs(target.y - centerY) - bounds.height / 2;
            if (gapX >= gapY) {
                int x = target.x >= centerX ? bounds.x + bounds.width : bounds.x;
                return new Anchor(new Point(x, inset(target.y, bounds.y, bounds.height)), true);
            }
            int y = target.y >= centerY ? bounds.y + bounds.height : bounds.y;
            return new Anchor(new Point(inset(target.x, bounds.x, bounds.width), y), false);
        }

        private static int inset(int coordinate, int edge, int size) {
            int padding = Math.min(12, size / 2);
            return Math.max(edge + padding, Math.min(edge + size - padding, coordinate));
        }
    }

    private static final class Route {
        final List<Point> vertices = new ArrayList<>();
        final List<Integer> insertionIndices = new ArrayList<>();

        Route(Point start) {
            vertices.add(start);
        }

        void lineTo(Point end, int insertionIndex) {
            if (!vertices.get(vertices.size() - 1).equals(end)) {
                vertices.add(end);
                insertionIndices.add(insertionIndex);
            }
        }

        void connect(Point end, boolean horizontalFirst, int insertionIndex) {
            Point start = vertices.get(vertices.size() - 1);
            Point bend = horizontalFirst ? new Point(end.x, start.y) : new Point(start.x, end.y);
            lineTo(bend, insertionIndex);
            lineTo(end, insertionIndex);
        }

        Path2D path() {
            Path2D path = new Path2D.Double();
            Point start = vertices.get(0);
            path.moveTo(start.x, start.y);
            for (int i = 1; i < vertices.size() - 1; i++) {
                Point before = vertices.get(i - 1);
                Point bend = vertices.get(i);
                Point after = vertices.get(i + 1);
                if ((before.x == bend.x) == (bend.x == after.x)) {
                    path.lineTo(bend.x, bend.y);
                    continue;
                }

                double incoming = before.distance(bend);
                double outgoing = bend.distance(after);
                double radius = Math.min(CORNER_RADIUS, Math.min(incoming, outgoing) / 2);
                path.lineTo(bend.x + (before.x - bend.x) * radius / incoming,
                        bend.y + (before.y - bend.y) * radius / incoming);
                path.quadTo(bend.x, bend.y,
                        bend.x + (after.x - bend.x) * radius / outgoing,
                        bend.y + (after.y - bend.y) * radius / outgoing);
            }
            Point end = vertices.get(vertices.size() - 1);
            path.lineTo(end.x, end.y);
            return path;
        }

        double distanceTo(Point point, int segment) {
            Point start = vertices.get(segment);
            Point end = vertices.get(segment + 1);
            return Line2D.ptSegDist(start.x, start.y, end.x, end.y, point.x, point.y);
        }
    }

    public boolean isAreaCrossing(Point selectionStart, Point selectionEnd) {
        Route route = route();
        for (int i = 1; i < route.vertices.size(); i++) {
            if (isAreaCrossing(route.vertices.get(i - 1), route.vertices.get(i), selectionStart, selectionEnd)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Determine if some line point crosses given area.
     *
     * @param selectionStart Left-top point of the area
     * @param selectionEnd   Bottom-right point of the area
     * @return true if the area covers some line point, false otherwise (or if line doesn't have points)
     */
    public boolean isAreaCrossingPoint(Point selectionStart, Point selectionEnd) {
        for (P p : points) {
            if (p.isInRectangle(selectionStart, selectionEnd)) {
                return true;
            }
        }
        return false;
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
     * @param palette colors to use for this render
     */
    public void draw(Graphics2D g, boolean preview, SchemaPalette palette) {
        Route route = route();
        List<Point> vertices = route.vertices;
        Color lineColor = selected && !preview ? palette.selection : palette.connection;
        Stroke stroke = g.getStroke();
        g.setStroke(thickLine);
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
            g.setColor(palette.connectionHandle);
            points.forEach(point -> drawHandle(g, visiblePoint(point)));
        }
        g.setStroke(stroke);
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
            Point visible = visiblePoint(point);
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

    public Element from() {
        return elementFrom;
    }

    public Element to() {
        return elementTo;
    }

    public boolean isBidirectional() {
        return bidirectional;
    }

    public void setBidirectional(boolean bidirectional) {
        this.bidirectional = bidirectional;
    }

    public String fromPort() {
        return fromPort;
    }

    public String toPort() {
        return toPort;
    }

    public void setPorts(String fromPort, String toPort) {
        ContextPool.requirePortId(fromPort);
        ContextPool.requirePortId(toPort);
        this.fromPort = fromPort;
        this.toPort = toPort;
    }

    public boolean isOrdinary() {
        return ContextPool.DEFAULT_PORT.equals(fromPort) && ContextPool.DEFAULT_PORT.equals(toPort);
    }

    public boolean allowsLookup(String requester, String provider) {
        return PluginConnection.allowsLookup(elementFrom.getPluginId(), elementTo.getPluginId(),
                bidirectional, requester, provider);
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
        if (clickPoint == null) {
            return -1;
        }
        Route route = route();
        double nearest = SELECTION_TOLERANCE;
        int index = -1;
        for (int i = 0; i < route.insertionIndices.size(); i++) {
            double distance = route.distanceTo(clickPoint, i);
            if (distance <= nearest) {
                nearest = distance;
                index = route.insertionIndices.get(i);
            }
        }
        return index;
    }

    public double distanceTo(Point clickPoint) {
        Route route = route();
        double nearest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < route.insertionIndices.size(); i++) {
            nearest = Math.min(nearest, route.distanceTo(clickPoint, i));
        }
        return nearest <= SELECTION_TOLERANCE ? nearest : Double.POSITIVE_INFINITY;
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
