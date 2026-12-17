/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.rules.TemporaryFolder;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;

public final class SchemaTestSupport {
    private SchemaTestSupport() {
    }

    public static ComputerConfig createComputerConfig(TemporaryFolder temporaryFolder, String name) throws IOException {
        FileConfig config = FileConfig.of(temporaryFolder.newFile(name.replace(' ', '_') + ".toml"));
        config.set("name", name);
        return new ComputerConfig(config);
    }

    public static AppSettings createAppSettings(boolean useGrid, int gridGap) {
        AppSettings settings = new AppSettings(Config.inMemory(), false);
        settings.setUseSchemaGrid(useGrid);
        settings.setSchemaGridGap(gridGap);
        return settings;
    }

    public static PluginConfig pluginConfig(String id, PLUGIN_TYPE pluginType, String pluginFile, int x, int y) {
        return PluginConfig.create(id, pluginType, id, pluginFile, SchemaPoint.of(x, y), Config.inMemory());
    }

    public static Graphics2D createGraphics() {
        return new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB).createGraphics();
    }

    public static void measure(Schema schema) {
        Graphics2D graphics = createGraphics();
        try {
            schema.measure(graphics);
        } finally {
            graphics.dispose();
        }
    }

    public static BufferedImage paint(DrawingPanel panel) {
        BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
        panel.setSize(image.getWidth(), image.getHeight());
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, image.getWidth(), image.getHeight());
            panel.paintComponent(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    public static Point location(P point) {
        return new Point(point.ix(), point.iy());
    }

    public static void press(DrawingPanel panel, int x, int y) {
        press(panel, MouseEvent.BUTTON1, x, y);
    }

    public static void press(DrawingPanel panel, int button, int x, int y) {
        panel.mousePressed(mouseEvent(panel, MouseEvent.MOUSE_PRESSED, button, x, y));
    }

    public static void dragTo(DrawingPanel panel, int x, int y) {
        panel.mouseDragged(mouseEvent(panel, MouseEvent.MOUSE_DRAGGED, MouseEvent.NOBUTTON, x, y));
    }

    public static void release(DrawingPanel panel, int x, int y) {
        release(panel, MouseEvent.BUTTON1, x, y);
    }

    public static void release(DrawingPanel panel, int button, int x, int y) {
        panel.mouseReleased(mouseEvent(panel, MouseEvent.MOUSE_RELEASED, button, x, y));
    }

    public static void click(DrawingPanel panel, int x, int y) {
        click(panel, MouseEvent.BUTTON1, x, y);
    }

    public static void click(DrawingPanel panel, int button, int x, int y) {
        press(panel, button, x, y);
        release(panel, button, x, y);
        panel.mouseClicked(mouseEvent(panel, MouseEvent.MOUSE_CLICKED, button, x, y));
    }

    public static void dragAndDrop(DrawingPanel panel, int fromX, int fromY, int toX, int toY) {
        press(panel, fromX, fromY);
        dragTo(panel, toX, toY);
        release(panel, toX, toY);
    }

    public static void moveTo(DrawingPanel panel, int x, int y) {
        panel.mouseMoved(mouseEvent(panel, MouseEvent.MOUSE_MOVED, MouseEvent.NOBUTTON, x, y));
    }

    private static MouseEvent mouseEvent(Component source, int id, int button, int x, int y) {
        return new MouseEvent(source, id, System.currentTimeMillis(), 0, x, y, 1, false, button);
    }
}
