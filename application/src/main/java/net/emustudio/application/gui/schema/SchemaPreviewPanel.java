/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

/**
 * Shows a schema of a computer. All of the schema is visible until the user zooms it; then it can be scrolled if the
 * panel is in a scroll pane.
 */
public class SchemaPreviewPanel extends JPanel implements Scrollable {
    private final static Logger LOGGER = LoggerFactory.getLogger(SchemaPreviewPanel.class);
    private final static double ZOOM_STEP = 1.25;
    private final static int SCROLL_UNIT = 24;

    private final Dialogs dialogs;

    private Schema schema;
    private File lastImageFile;
    private boolean fitted = true;
    private double zoom = 1; // the biggest zoom if the schema is fitted

    public SchemaPreviewPanel(Schema schema, Dialogs dialogs) {
        this.dialogs = Objects.requireNonNull(dialogs);
        this.schema = schema;

        setDoubleBuffered(true);
        setOpaque(true);
        bindKeys("zoom-in", () -> zoom(1, visibleCenter()), KeyEvent.VK_PLUS, KeyEvent.VK_EQUALS, KeyEvent.VK_ADD);
        bindKeys("zoom-out", () -> zoom(-1, visibleCenter()), KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT);
        bindKeys("zoom-fit", this::fit, KeyEvent.VK_0, KeyEvent.VK_NUMPAD0);
    }

    private void bindKeys(String name, Runnable action, int... keyCodes) {
        for (int keyCode : keyCodes) {
            getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(keyCode, InputEvent.CTRL_DOWN_MASK), name);
        }
        getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    @Override
    public void updateUI() {
        super.updateUI();
        setBackground(SchemaPalette.current().background);
    }

    /**
     * Shows all of a schema, not bigger than in its original size.
     *
     * @param schema schema; null to show nothing
     */
    public void setSchema(Schema schema) {
        this.schema = schema;
        fit(1);
    }

    /**
     * Fits the schema to the visible area, also after the size of the area changes.
     */
    public void fit() {
        fit(DrawingPanel.MAX_ZOOM);
    }

    private void fit(double maxZoom) {
        fitted = true;
        zoom = maxZoom;
        revalidate();
        repaint();
    }

    /**
     * Zooms the schema.
     *
     * @param steps  number of steps; negative to make the schema smaller
     * @param anchor point of this panel; the part of the schema which is there stays at the same place of the screen
     */
    public void zoom(double steps, Point anchor) {
        if (schema == null) {
            return;
        }
        Rectangle bounds = measureSchema();
        double oldScale = getScale(bounds);
        double schemaX = (anchor.x - (getWidth() - bounds.width * oldScale) / 2) / oldScale;
        double schemaY = (anchor.y - (getHeight() - bounds.height * oldScale) / 2) / oldScale;

        fitted = false;
        zoom = Math.max(DrawingPanel.MIN_ZOOM, Math.min(DrawingPanel.MAX_ZOOM, oldScale * Math.pow(ZOOM_STEP, steps)));
        revalidate();
        repaint();

        if (getParent() instanceof JViewport) {
            JViewport viewport = (JViewport) getParent();
            Point position = viewport.getViewPosition();
            viewport.getParent().validate(); // the new size of this panel and of the visible area
            double x = (getWidth() - bounds.width * zoom) / 2 + schemaX * zoom - (anchor.x - position.x);
            double y = (getHeight() - bounds.height * zoom) / 2 + schemaY * zoom - (anchor.y - position.y);
            viewport.setViewPosition(new Point(
                    (int) Math.round(Math.max(0, Math.min(getWidth() - viewport.getWidth(), x))),
                    (int) Math.round(Math.max(0, Math.min(getHeight() - viewport.getHeight(), y)))
            ));
        }
    }

    private Point visibleCenter() {
        Rectangle visible = getVisibleRect();
        return new Point((int) visible.getCenterX(), (int) visible.getCenterY());
    }

    private double getScale(Rectangle bounds) {
        return fitted
                ? Math.min(zoom, Math.min((double) getWidth() / bounds.width, (double) getHeight() / bounds.height))
                : zoom;
    }

    @Override
    public Dimension getPreferredSize() {
        if (schema == null || isPreferredSizeSet()) {
            return super.getPreferredSize();
        }
        Rectangle bounds = measureSchema();
        double scale = fitted ? 1 : zoom;
        return new Dimension((int) Math.ceil(bounds.width * scale), (int) Math.ceil(bounds.height * scale));
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
        return SCROLL_UNIT;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
        return orientation == SwingConstants.VERTICAL ? visible.height : visible.width;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return fitted || getParent().getWidth() > getPreferredSize().width;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return fitted || getParent().getHeight() > getPreferredSize().height;
    }

    @Override
    public void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (schema != null) {
            Graphics2D graphics = (Graphics2D) g.create();
            Rectangle bounds = measureSchema(graphics, false);
            drawSchema(graphics, bounds, getWidth(), getHeight(), getScale(bounds));
            graphics.dispose();
        }
    }

    public void saveSchemaImage() {
        if (schema != null) {
            Path currentDirectory = Optional
                    .ofNullable(lastImageFile)
                    .map(File::getParentFile)
                    .map(File::toPath)
                    .orElse(Path.of(System.getProperty("user.dir")));

            dialogs.saveFile(
                    "Save schema image", currentDirectory, List.of(new FileType("PNG image", "png"))
            ).ifPresent(path -> {
                lastImageFile = path.toFile();

                Rectangle bounds = measureSchema(true);
                BufferedImage bi = new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = bi.createGraphics();
                graphics.setColor(getBackground());
                graphics.fillRect(0, 0, bounds.width, bounds.height);
                drawSchema(graphics, bounds, bounds.width, bounds.height, 1);
                graphics.dispose();
                writeImage(bi, lastImageFile);
            });
        } else {
            dialogs.showError("Could not save schema image: schema is not set.", "Save schema image");
        }
    }

    private void writeImage(BufferedImage image, File file) {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws IOException {
                ImageIO.write(image, "png", file);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (ExecutionException e) {
                    LOGGER.error("Could not save schema image.", e.getCause());
                    dialogs.showError("Could not save schema image. Please see log file for details.", "Save schema image");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private Rectangle measureSchema() {
        return measureSchema(false);
    }

    private Rectangle measureSchema(boolean wholeTitles) {
        Graphics2D measuring = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        try {
            return measureSchema(measuring, wholeTitles);
        } finally {
            measuring.dispose();
        }
    }

    /**
     * @return area of the schema with margins
     */
    private Rectangle measureSchema(Graphics2D graphics, boolean wholeTitles) {
        schema.measure(graphics, wholeTitles);
        Rectangle bounds = new Rectangle(0, 0, -1, -1); // nothing is in it, not even a point
        schema.getAllElements().forEach(element -> bounds.add(element.getRectangle()));
        schema.getConnectionLines().stream()
                .flatMap(line -> line.getPoints().stream())
                .forEach(point -> bounds.add(new Rectangle(point.ix(), point.iy(), 1, 1)));
        if (bounds.width < 0) {
            return new Rectangle(1, 1);
        }
        bounds.grow(Schema.MIN_LEFT_MARGIN, Schema.MIN_TOP_MARGIN);
        return bounds;
    }

    private void drawSchema(Graphics2D graphics, Rectangle bounds, int width, int height, double scale) {
        graphics.translate((width - bounds.width * scale) / 2, (height - bounds.height * scale) / 2);
        graphics.scale(scale, scale);
        graphics.translate(-bounds.x, -bounds.y);
        schema.draw(graphics, true);
    }
}
