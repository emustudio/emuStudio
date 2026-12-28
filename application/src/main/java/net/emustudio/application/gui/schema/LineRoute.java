/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import java.awt.*;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

/**
 * The way of a connection line from one element to another. It has only horizontal and vertical segments.
 */
final class LineRoute {
    private final static int CORNER_RADIUS = 7;

    final List<Point> vertices = new ArrayList<>();
    private final List<Integer> insertionIndices = new ArrayList<>();

    private LineRoute(Point start) {
        vertices.add(start);
    }

    /**
     * Finds the way between two elements.
     *
     * @param from      bounds of the first element
     * @param to        bounds of the second element
     * @param waypoints points which the line goes through
     * @return the way
     */
    static LineRoute between(Rectangle from, Rectangle to, List<P> waypoints) {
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
            return direct(from, to, first);
        }

        Point firstPoint = visiblePoint(waypoints.get(first));
        Point lastPoint = visiblePoint(waypoints.get(last));
        Anchor start = Anchor.toward(from, firstPoint);
        Anchor end = Anchor.toward(to, lastPoint);
        LineRoute route = new LineRoute(start.point);
        route.connect(firstPoint, start.horizontal, first);
        for (int i = first + 1; i <= last; i++) {
            route.connect(visiblePoint(waypoints.get(i)), true, i);
        }
        route.connect(end.point, !end.horizontal, last + 1);
        return route;
    }

    private static LineRoute direct(Rectangle from, Rectangle to, int insertionIndex) {
        Point start = new Point((int) from.getCenterX(), (int) from.getCenterY());
        Point end = new Point((int) to.getCenterX(), (int) to.getCenterY());
        int gapX = Math.max(to.x - (from.x + from.width), from.x - (to.x + to.width));
        int gapY = Math.max(to.y - (from.y + from.height), from.y - (to.y + to.height));
        if (gapX <= 0 && gapY <= 0) {
            return new LineRoute(start);
        }

        boolean horizontal = gapX >= gapY;
        if (horizontal) {
            start.x = end.x > start.x ? from.x + from.width : from.x;
            end.x = start.x > end.x ? to.x + to.width : to.x;
        } else {
            start.y = end.y > start.y ? from.y + from.height : from.y;
            end.y = start.y > end.y ? to.y + to.height : to.y;
        }

        LineRoute route = new LineRoute(start);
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

    static Point visiblePoint(P point) {
        return new Point(Math.max(Schema.MIN_LEFT_MARGIN, point.ix()), Math.max(Schema.MIN_TOP_MARGIN, point.iy()));
    }

    /**
     * @return the way with rounded corners
     */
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

    /**
     * @param leftTop     left top corner of an area
     * @param rightBottom right bottom corner of the area
     * @return whether at least a part of the way is in the area
     */
    boolean crosses(Point leftTop, Point rightBottom) {
        for (int i = 1; i < vertices.size(); i++) {
            Point start = vertices.get(i - 1);
            Point end = vertices.get(i);
            // enough for a horizontal or a vertical segment
            if (Math.min(start.x, end.x) <= rightBottom.x && Math.max(start.x, end.x) >= leftTop.x
                    && Math.min(start.y, end.y) <= rightBottom.y && Math.max(start.y, end.y) >= leftTop.y) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return distance of the point from the way; infinity if the way has no segments
     */
    double distanceTo(Point point) {
        double nearest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < insertionIndices.size(); i++) {
            nearest = Math.min(nearest, distanceTo(point, i));
        }
        return nearest;
    }

    /**
     * @param point       a point near the way
     * @param maxDistance how far the point can be
     * @return index of the waypoint before which the point belongs; -1 if the point is too far
     */
    int insertionIndex(Point point, double maxDistance) {
        double nearest = maxDistance;
        int index = -1;
        for (int i = 0; i < insertionIndices.size(); i++) {
            double distance = distanceTo(point, i);
            if (distance <= nearest) {
                nearest = distance;
                index = insertionIndices.get(i);
            }
        }
        return index;
    }

    private double distanceTo(Point point, int segment) {
        Point start = vertices.get(segment);
        Point end = vertices.get(segment + 1);
        return Line2D.ptSegDist(start.x, start.y, end.x, end.y, point.x, point.y);
    }

    private void lineTo(Point end, int insertionIndex) {
        if (!vertices.get(vertices.size() - 1).equals(end)) {
            vertices.add(end);
            insertionIndices.add(insertionIndex);
        }
    }

    private void connect(Point end, boolean horizontalFirst, int insertionIndex) {
        Point start = vertices.get(vertices.size() - 1);
        Point bend = horizontalFirst ? new Point(end.x, start.y) : new Point(start.x, end.y);
        lineTo(bend, insertionIndex);
        lineTo(end, insertionIndex);
    }

    /**
     * A point at the border of an element where the way starts or ends.
     */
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
}
