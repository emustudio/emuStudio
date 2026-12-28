/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.ui.Dialogs;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;

import static net.emustudio.application.gui.dialogs.PluginLibraryPanelTest.find;
import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;

public class SchemaViewTest {
    private static final Dimension SIZE = new Dimension(300, 200);

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ComputerConfig computer;
    private Schema schema;
    private SchemaPreviewPanel preview;
    private JViewport viewport;
    private JButton fit;

    @Before
    public void setUp() throws Exception {
        Path file = folder.newFile("computer.toml").toPath();
        Files.writeString(file, "name = \"Test\"\n"
                + "[CPU]\nid = \"cpu\"\ntype = \"CPU\"\nname = \"cpu\"\npath = \"cpu.jar\"\nschemaPoint = \"100,100\"\n"
                + "[MEMORY]\nid = \"mem\"\ntype = \"MEMORY\"\nname = \"mem\"\npath = \"mem.jar\"\n"
                + "schemaPoint = \"700,500\"\n");
        computer = ComputerConfig.load(file);
        schema = new Schema(computer, new AppSettings(Config.inMemory(), RunMode.GUI));
        SwingUtilities.invokeAndWait(() -> {
            preview = new SchemaPreviewPanel(schema, mock(Dialogs.class));
            JComponent view = DialogParts.schemaView(preview);
            view.setSize(SIZE);
            view.addNotify(); // otherwise validate() does nothing
            view.validate();
            viewport = (JViewport) preview.getParent();
            fit = find(view, JButton.class);
        });
    }

    @After
    public void tearDown() {
        computer.close();
    }

    @Test
    public void testZoomKeepsPlaceUnderMouse() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(SIZE, preview.getSize());
            // the center of the schema is in the center of the panel in every zoom
            for (int i = 0; i < 4; i++) {
                turnWheel(-1, InputEvent.CTRL_DOWN_MASK, new Point(150, 100));
            }
            assertTrue(preview.getWidth() > SIZE.width && preview.getHeight() > SIZE.height);
            Rectangle visible = viewport.getViewRect();
            assertEquals(preview.getWidth() / 2.0, visible.x + 150, 2);
            assertEquals(preview.getHeight() / 2.0, visible.y + 100, 2);
        });
    }

    @Test
    public void testWheelWithoutControlDoesNotZoom() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            turnWheel(-1, 0, new Point(150, 100));
            assertEquals(SIZE, preview.getSize());
        });
    }

    @Test
    public void testFitButtonAndNewSchemaShowAll() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            preview.zoom(5, new Point(150, 100));
            assertNotEquals(SIZE, preview.getSize());
            fit.doClick(0);
            viewport.getParent().validate();
            assertEquals(SIZE, preview.getSize());

            preview.zoom(5, new Point(150, 100));
            preview.setSchema(schema);
            viewport.getParent().validate();
            assertEquals(SIZE, preview.getSize());
        });
    }

    @Test
    public void testFitEnlargesSmallSchemaButNewSchemaIsNotEnlarged() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            preview.setSize(1600, 1200);
            int original = drawnWidth();
            preview.fit();
            assertTrue(drawnWidth() > original * 1.5);
            preview.setSchema(schema);
            assertEquals(original, drawnWidth());
        });
    }

    private int drawnWidth() {
        BufferedImage image = new BufferedImage(preview.getWidth(), preview.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics graphics = image.createGraphics();
        preview.paint(graphics);
        graphics.dispose();
        int[] columns = IntStream.range(0, image.getWidth()).filter(x -> IntStream.range(0, image.getHeight())
                .anyMatch(y -> image.getRGB(x, y) != preview.getBackground().getRGB())).toArray();
        return columns[columns.length - 1] - columns[0];
    }

    private void turnWheel(int rotation, int modifiers, Point point) {
        viewport.getParent().dispatchEvent(new MouseWheelEvent(
                viewport.getParent(), MouseEvent.MOUSE_WHEEL, 0, modifiers, point.x, point.y, 0, false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation
        ));
    }
}
