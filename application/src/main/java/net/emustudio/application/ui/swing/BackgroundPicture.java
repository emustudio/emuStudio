/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.Background;
import net.emustudio.application.ui.WindowWidget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;

/**
 * Loaded picture around a screen. It is scaled to the size of the component, and keeps its proportions.
 */
final class BackgroundPicture {
    private static final Logger LOGGER = LoggerFactory.getLogger(BackgroundPicture.class);

    final Background background;
    final int width;
    final int height;
    private final Image image;

    private BackgroundPicture(Background background, ImageIcon icon) {
        this.background = background;
        this.width = icon.getIconWidth();
        this.height = icon.getIconHeight();
        this.image = icon.getImage();
    }

    /**
     * Loads the picture.
     *
     * @param background background of a screen
     * @param window     window of the screen, for the log
     * @return picture; null if there is no background or it could not be loaded
     */
    static BackgroundPicture load(Background background, WindowWidget window) {
        if (background == null) {
            return null;
        }
        ImageIcon icon = SwingIcons.load(background.image);
        if (icon.getIconWidth() < 1 || icon.getIconHeight() < 1) {
            LOGGER.warn("Could not load picture {} of window \"{}\"", background.image, window.getTitle());
            return null;
        }
        return new BackgroundPicture(background, icon);
    }

    /**
     * Returns the place of the picture, which is in the middle of the component.
     *
     * @param component component
     * @return transformation from pixels of the picture to the component
     */
    AffineTransform transform(Component component) {
        double scale = Math.min((double) component.getWidth() / width, (double) component.getHeight() / height);
        AffineTransform transform = AffineTransform.getTranslateInstance(
                (component.getWidth() - width * scale) / 2, (component.getHeight() - height * scale) / 2);
        transform.scale(scale, scale);
        return transform;
    }

    /**
     * Draws the picture.
     *
     * @param g graphics, transformed to pixels of the picture
     */
    void paint(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, null);
    }
}
