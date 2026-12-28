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
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

/**
 * Shows a schema of a computer. A schema bigger than the panel is shown smaller.
 */
public class SchemaPreviewPanel extends JPanel {
    private final static Logger LOGGER = LoggerFactory.getLogger(SchemaPreviewPanel.class);

    private final Dialogs dialogs;

    private Schema schema;
    private File lastImageFile;

    public SchemaPreviewPanel(Schema schema, Dialogs dialogs) {
        this.dialogs = Objects.requireNonNull(dialogs);
        this.schema = schema;

        setDoubleBuffered(true);
        setOpaque(true);
    }

    @Override
    public void updateUI() {
        super.updateUI();
        setBackground(SchemaPalette.current().background);
    }

    public void setSchema(Schema schema) {
        this.schema = schema;
        repaint();
    }

    @Override
    public void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (schema != null) {
            Graphics2D graphics = (Graphics2D) g.create();
            drawSchema(graphics, measureSchema(graphics), getWidth(), getHeight());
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

                Graphics2D measuring = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
                Rectangle bounds = measureSchema(measuring);
                measuring.dispose();

                BufferedImage bi = new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = bi.createGraphics();
                graphics.setColor(getBackground());
                graphics.fillRect(0, 0, bounds.width, bounds.height);
                drawSchema(graphics, bounds, bounds.width, bounds.height);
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

    /**
     * @return area of the schema with margins
     */
    private Rectangle measureSchema(Graphics2D graphics) {
        schema.measure(graphics);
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

    private void drawSchema(Graphics2D graphics, Rectangle bounds, int width, int height) {
        double scale = Math.min(1, Math.min((double) width / bounds.width, (double) height / bounds.height));
        graphics.translate((width - bounds.width * scale) / 2, (height - bounds.height * scale) / 2);
        graphics.scale(scale, scale);
        graphics.translate(-bounds.x, -bounds.y);
        schema.draw(graphics, true);
    }
}
