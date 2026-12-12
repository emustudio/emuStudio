/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.components;

import net.emustudio.application.settings.SchemaPoint;

import java.awt.*;

/**
 * Mutable 2D point with {@code double} coordinates, used when drawing and editing the computer schema.
 * <p>
 * Each coordinate is {@code volatile}, but updates that change both coordinates, such as {@link #move(P)},
 * are not atomic.
 */
public class P {
    /**
     * Horizontal coordinate.
     */
    public volatile double x;

    /**
     * Vertical coordinate.
     */
    public volatile double y;

    private P(double x, double y) {
        this.x = x;
        this.y = y;
    }

    /**
     * Creates a point from {@code double} coordinates.
     *
     * @param x horizontal coordinate
     * @param y vertical coordinate
     * @return new point
     */
    public static P of(double x, double y) {
        return new P(x, y);
    }

    /**
     * Creates a point from {@code int} coordinates.
     *
     * @param x horizontal coordinate
     * @param y vertical coordinate
     * @return new point
     */
    public static P of(int x, int y) {
        return new P(x, y);
    }

    /**
     * Creates a point from a point stored in the computer config file.
     *
     * @param schemaPoint computer schema point
     * @return new point with the same coordinates
     */
    public static P of(SchemaPoint schemaPoint) {
        return new P(schemaPoint.x, schemaPoint.y);
    }

    /**
     * Creates a point from an AWT point.
     *
     * @param point AWT point
     * @return new point with the same coordinates
     */
    public static P of(Point point) {
        return new P(point.getX(), point.getY());
    }

    /**
     * Returns the horizontal coordinate as {@code int}, truncated toward zero.
     *
     * @return horizontal coordinate
     */
    public int ix() {
        return (int) x;
    }

    /**
     * Returns the vertical coordinate as {@code int}, truncated toward zero.
     *
     * @return vertical coordinate
     */
    public int iy() {
        return (int) y;
    }

    /**
     * Moves this point to the coordinates of another point.
     *
     * @param p target point
     */
    public void move(P p) {
        this.x = p.x;
        this.y = p.y;
    }

    /**
     * Subtracts another point from this point. This point is unchanged.
     *
     * @param other point to subtract
     * @return new point {@code (x - other.x, y - other.y)}
     */
    public P minus(P other) {
        return new P(x - other.x, y - other.y);
    }

    /**
     * Returns this point shifted by the given offsets. This point is unchanged.
     *
     * @param diffX horizontal offset
     * @param diffY vertical offset
     * @return new point {@code (x + diffX, y + diffY)}
     */
    public P diff(int diffX, int diffY) {
        return new P(x + diffX, y + diffY);
    }

    /**
     * Creates a copy of this point.
     *
     * @return new point with the same coordinates
     */
    public P copy() {
        return new P(x, y);
    }

    /**
     * Checks whether this point lies inside a rectangle. Rectangle borders are included.
     *
     * @param leftTop     top-left corner of the rectangle
     * @param rightBottom bottom-right corner of the rectangle
     * @return {@code true} if this point lies inside the rectangle or on its border
     */
    public boolean isInRectangle(Point leftTop, Point rightBottom) {
        return ((x >= leftTop.x) && (x <= rightBottom.x) && (y >= leftTop.y) && (y <= rightBottom.y));
    }

    /**
     * Converts this point to a computer schema point, truncating coordinates to {@code int}.
     *
     * @return computer schema point
     */
    public SchemaPoint toSchemaPoint() {
        return SchemaPoint.of(ix(), iy());
    }
}
