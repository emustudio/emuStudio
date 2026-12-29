/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.Image;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;

/**
 * Place of a widget in a picture. Coordinates are in pixels of the picture; components are scaled with it.
 */
final class PicturePlace {
    private final ImageView picture;
    private final Area area;
    private Rectangle bounds;

    PicturePlace(ImageView picture, Area area) {
        this.picture = picture;
        this.area = area;
        this.bounds = areaBounds();
    }

    /**
     * @return false if the picture is not shown, so a screen looks as if it was not in a picture
     */
    boolean isShown() {
        return picture.isPictureShown();
    }

    boolean isCircle() {
        return area.isCircle();
    }

    Rectangle areaBounds() {
        return new Rectangle(area.getX(), area.getY(), area.getWidth(), area.getHeight());
    }

    /**
     * @return area which the component covers
     */
    Rectangle bounds() {
        return bounds;
    }

    /**
     * Makes the component larger than the area.
     *
     * @param bounds area which the component should cover
     */
    void setBounds(Rectangle bounds) {
        if (!bounds.equals(this.bounds)) {
            this.bounds = bounds;
            picture.component().revalidate();
        }
    }

    /**
     * Returns how the component is scaled and moved.
     *
     * @param component component of the widget
     * @return transformation from the picture to the component
     */
    AffineTransform transformFor(Component component) {
        AffineTransform transform = AffineTransform.getTranslateInstance(-component.getX(), -component.getY());
        transform.concatenate(picture.pictureTransform());
        return transform;
    }

    /**
     * Tells whether a point is in the area.
     *
     * @param component component of the widget
     * @param x         x in the component
     * @param y         y in the component
     * @param reach     how many times the area is larger for this purpose
     * @return true if it is inside
     */
    boolean contains(Component component, int x, int y, double reach) {
        Rectangle place = areaBounds();
        AffineTransform transform = transformFor(component);
        transform.translate(place.getCenterX(), place.getCenterY());
        transform.scale(reach, reach);
        transform.translate(-place.getCenterX(), -place.getCenterY());
        return transform.createTransformedShape(shape()).contains(x + 0.5, y + 0.5);
    }

    /**
     * Paints the area from the picture with a state of parts. It paints nothing if there is no such picture.
     */
    void paintState(Graphics g, Component component, Image.State state) {
        ImageIcon icon = SwingIcons.load(picture.widget.getImage(state));
        if (icon != null) {
            paint(g, component, icon, 0);
        }
    }

    boolean hasState(Image.State state) {
        return picture.widget.getImage(state) != null;
    }

    /**
     * Paints the area turned around its middle.
     */
    void paintTurned(Graphics g, Component component, double degrees) {
        if (degrees != 0) {
            paint(g, component, picture.getIcon(), degrees);
        }
    }

    /**
     * Fills the area.
     */
    void fill(Graphics g, Component component, Color color) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.transform(transformFor(component));
            g2.setColor(color);
            g2.fill(shape());
        } finally {
            g2.dispose();
        }
    }

    /**
     * Focuses the first screen of the picture, so the user can type after a click on a part.
     */
    void focusScreen() {
        picture.focusScreen();
    }

    private void paint(Graphics g, Component component, ImageIcon icon, double degrees) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.transform(transformFor(component));
            g2.clip(shape());
            g2.rotate(Math.toRadians(degrees), areaBounds().getCenterX(), areaBounds().getCenterY());
            g2.drawImage(icon.getImage(), 0, 0, null);
        } finally {
            g2.dispose();
        }
    }

    private Shape shape() {
        return area.isCircle()
                ? new Ellipse2D.Double(area.getX(), area.getY(), area.getWidth(), area.getHeight())
                : new Rectangle2D.Double(area.getX(), area.getY(), area.getWidth(), area.getHeight());
    }
}
