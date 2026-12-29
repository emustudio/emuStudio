/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ImageWidget;
import net.emustudio.application.ui.PixelScreenWidget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Picture. Each widget inside has its own component, which draws only what is different from the picture. So the widgets
 * work also with assistive technologies.
 */
final class ImageView extends SwingView<ImageWidget> {
    private static final Logger LOGGER = LoggerFactory.getLogger(ImageView.class);
    private static final Color AROUND_PIXELS = new Color(0x171817);
    private static final int PREFERRED_SCREEN_WIDTH = 512;

    private final Picture picture = new Picture();
    private final List<PartView> parts = new ArrayList<>();
    private URL url;
    private boolean created;
    private boolean focusesScreen;
    private Dimension placedSize;

    ImageView(ImageWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    JComponent component() {
        return picture;
    }

    @Override
    JComponent focused() {
        return parts.stream().filter(part -> part.part.isScreen()).findFirst()
                .map(part -> part.view.focused()).orElse(picture);
    }

    @Override
    boolean fillsWidth() {
        return widget.getWidth() > 0; // it is smaller if the place is narrower
    }

    @Override
    boolean isScaledPicture() {
        return isPictureShown() && isScaled();
    }

    boolean isPictureShown() {
        return getIcon() != null;
    }

    ImageIcon getIcon() {
        return (ImageIcon) picture.getIcon();
    }

    /**
     * @return transformation from the picture to its component
     */
    AffineTransform pictureTransform() {
        return Parts.fit(picture, getIcon().getIconWidth(), getIcon().getIconHeight());
    }

    void focusScreen() {
        if (focusesScreen) {
            focused().requestFocusInWindow();
        }
    }

    @Override
    void update() {
        boolean wasShown = isPictureShown();
        updateIcon();
        boolean shownChanged = wasShown != isPictureShown();
        picture.setOpaque(isPictureShown() && hasPixels());
        addParts();
        if (shownChanged) {
            parts.forEach(part -> part.view.refresh());
        }
        Dimension size = picture.getPreferredSize();
        if (shownChanged || !size.equals(placedSize)) {
            placedSize = size;
            picture.revalidate();
        }
        picture.repaint();
        if (shownChanged && created) {
            Parts.fitWindow(picture);
        }
        created = true;
    }

    private void updateIcon() {
        URL newUrl = widget.getImage();
        if (created && Objects.equals(url, newUrl)) {
            return;
        }
        url = newUrl;
        ImageIcon icon = SwingIcons.load(newUrl);
        if (icon != null && (icon.getIconWidth() < 1 || icon.getIconHeight() < 1)) {
            LOGGER.warn("Could not load picture {} of window \"{}\"", newUrl, widget.getWindow().getTitle());
            icon = null;
        }
        picture.setIcon(icon);
    }

    private void addParts() {
        List<ImageWidget.Part> all = widget.getParts();
        for (ImageWidget.Part part : all.subList(parts.size(), all.size())) {
            PicturePlace place = new PicturePlace(this, part.area);
            SwingView<?> view = Views.createPart(part.widget, place, scheduler);
            parts.add(new PartView(part, place, view));
            picture.add(view.component());
            view.start(this);
            if (part.isScreen() && !focusesScreen) {
                focusesScreen = true;
                picture.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mousePressed(MouseEvent e) {
                        focusScreen();
                    }
                });
            }
            picture.revalidate();
        }
    }

    @Override
    void enabledChanged() {
        parts.forEach(part -> part.view.refresh());
    }

    @Override
    void dispose() {
        super.dispose();
        parts.forEach(part -> part.view.dispose());
    }

    private boolean isScaled() {
        return widget.getWidth() > 0 || widget.hasScreen();
    }

    private boolean hasPixels() {
        return widget.getParts().stream().anyMatch(part -> part.widget instanceof PixelScreenWidget);
    }

    /**
     * Pictures with pixels are usually larger than the pixels need. A text has the size of its font.
     */
    private double preferredScale() {
        double scale = 0;
        for (ImageWidget.Part part : widget.getParts()) {
            if (part.widget instanceof PixelScreenWidget) {
                int width = ((PixelScreenWidget) part.widget).getWidth();
                int enlarged = Math.max(1, Math.round((float) PREFERRED_SCREEN_WIDTH / width));
                scale = Math.max(scale, (double) width * enlarged / part.area.getWidth());
            } else if (part.isScreen()) {
                return 1;
            }
        }
        return Math.min(1, scale);
    }

    private static final class PartView {
        private final ImageWidget.Part part;
        private final PicturePlace place;
        private final SwingView<?> view;

        private PartView(ImageWidget.Part part, PicturePlace place, SwingView<?> view) {
            this.part = part;
            this.place = place;
            this.view = view;
        }

        private boolean isShownWithoutPicture() {
            return part.isScreen() && view.component().isVisible();
        }
    }

    private final class Picture extends JLabel {

        @Override
        public Dimension getPreferredSize() {
            if (!isPictureShown()) {
                return sizeOfScreens(false);
            }
            if (widget.getWidth() > 0) {
                return new Dimension(widget.getWidth(), widget.getHeight());
            }
            if (!widget.hasScreen()) {
                return super.getPreferredSize();
            }
            double scale = preferredScale();
            return new Dimension(
                    (int) Math.ceil(getIcon().getIconWidth() * scale), (int) Math.ceil(getIcon().getIconHeight() * scale)
            );
        }

        @Override
        public Dimension getMinimumSize() {
            if (!isPictureShown()) {
                return sizeOfScreens(true);
            }
            Dimension size = getPreferredSize();
            if (widget.hasScreen()) {
                return new Dimension(size.width / 2, size.height / 2);
            }
            return (widget.getWidth() > 0) ? new Dimension(0, size.height) : size;
        }

        private Dimension sizeOfScreens(boolean minimum) {
            Dimension sum = new Dimension();
            for (PartView part : parts) {
                if (part.isShownWithoutPicture()) {
                    JComponent screen = part.view.component();
                    Dimension size = minimum ? screen.getMinimumSize() : screen.getPreferredSize();
                    sum.width = Math.max(sum.width, size.width);
                    sum.height += size.height;
                }
            }
            return sum;
        }

        @Override
        public void doLayout() {
            if (isPictureShown()) {
                AffineTransform transform = pictureTransform();
                for (PartView part : parts) {
                    part.view.component().setBounds(transform.createTransformedShape(part.place.bounds()).getBounds());
                }
            } else {
                placeScreens();
            }
        }

        /**
         * Places screens below each other. Each of them gets space in the ratio of heights they want.
         */
        private void placeScreens() {
            int preferred = Math.max(1, getPreferredSize().height);
            int sum = 0;
            for (PartView part : parts) {
                JComponent component = part.view.component();
                if (part.isShownWithoutPicture()) {
                    int top = (int) ((long) getHeight() * sum / preferred);
                    sum += component.getPreferredSize().height;
                    int bottom = (int) ((long) getHeight() * sum / preferred);
                    component.setBounds(0, top, getWidth(), bottom - top);
                } else {
                    component.setBounds(0, 0, 0, 0);
                }
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (!isPictureShown()) {
                return;
            }
            if (!isScaled() && parts.isEmpty()) {
                super.paintComponent(g);
                return;
            }
            if (isOpaque()) {
                g.setColor(AROUND_PIXELS);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.transform(pictureTransform());
                g2.drawImage(ImageView.this.getIcon().getImage(), 0, 0, null);
            } finally {
                g2.dispose();
            }
        }
    }
}
