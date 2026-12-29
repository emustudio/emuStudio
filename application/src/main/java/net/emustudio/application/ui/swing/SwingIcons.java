/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BaseMultiResolutionImage;
import java.awt.image.MultiResolutionImage;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads icons for Swing.
 * <p>
 * An icon {@code name.png} can have optional siblings: {@code name@2x.png} for HiDPI screens, and {@code name-dark.png}
 * (with its own {@code name-dark@2x.png}) for the dark theme. All of them are chosen when the icon is painted, so icons
 * follow a change of the theme.
 * <p>
 * SVG icons need no siblings: they are sharp in any size, and FlatLaf replaces colors of its palette
 * ({@code Actions.*}) with the ones of the theme.
 */
public final class SwingIcons {
    private static final Map<URL, ImageIcon> ICONS = new ConcurrentHashMap<>();

    private SwingIcons() {
    }

    /**
     * Loads an icon.
     *
     * @param url image; can be null
     * @return icon; null if the URL is null
     */
    public static ImageIcon load(URL url) {
        return (url == null) ? null : ICONS.computeIfAbsent(
                url, u -> isVector(u) ? new FlatSVGIcon(u) : new ThemedIcon(images(u), 0)
        );
    }

    /**
     * Loads a square icon shown in another size than it has.
     *
     * @param url  image
     * @param size width and height
     * @return icon
     */
    public static ImageIcon load(URL url, int size) {
        return isVector(url) ? new FlatSVGIcon(url).derive(size, size) : new ThemedIcon(images(url), size);
    }

    /**
     * Loads an icon of a window.
     *
     * @param url image
     * @return the image in all available resolutions
     */
    public static List<Image> loadForWindow(URL url) {
        Image image = image(url);
        return (image instanceof MultiResolutionImage)
                ? ((MultiResolutionImage) image).getResolutionVariants() : List.of(image);
    }

    private static boolean isVector(URL url) {
        return url.getPath().endsWith(".svg");
    }

    private static Image[] images(URL url) {
        URL dark = sibling(url, "-dark");
        Image light = image(url);
        return new Image[]{light, (read(dark) == null) ? light : image(dark)};
    }

    private static Image image(URL url) {
        Image image = new ImageIcon(url).getImage();
        Image large = read(sibling(url, "@2x"));
        return (large == null) ? image : new BaseMultiResolutionImage(image, large);
    }

    /**
     * @return image; null if there is none
     */
    private static Image read(URL url) {
        try {
            return (url == null) ? null : ImageIO.read(url);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * @return URL of a file with the suffix before its extension; null if the file has no extension
     */
    private static URL sibling(URL url, String suffix) {
        String file = url.toString();
        int dot = file.lastIndexOf('.');
        if (dot <= file.lastIndexOf('/')) {
            return null;
        }
        try {
            return new URL(url, file.substring(0, dot) + suffix + file.substring(dot));
        } catch (MalformedURLException e) {
            return null;
        }
    }

    // FlatLaf makes disabled icons from ImageIcon only
    private static final class ThemedIcon extends ImageIcon {
        private final transient Image[] images;
        private final int size;

        /**
         * @param images light and dark image
         * @param size   width and height; 0 for the size of the image
         */
        private ThemedIcon(Image[] images, int size) {
            super(images[0]);
            this.images = images;
            this.size = size;
        }

        @Override
        public Image getImage() {
            return images[FlatLaf.isLafDark() ? 1 : 0];
        }

        @Override
        public int getIconWidth() {
            return (size == 0) ? super.getIconWidth() : size;
        }

        @Override
        public int getIconHeight() {
            return (size == 0) ? super.getIconHeight() : size;
        }

        @Override
        public synchronized void paintIcon(Component component, Graphics g, int x, int y) {
            Graphics2D scaled = (Graphics2D) g.create();
            scaled.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            scaled.drawImage(getImage(), x, y, getIconWidth(), getIconHeight(), component);
            scaled.dispose();
        }
    }
}
