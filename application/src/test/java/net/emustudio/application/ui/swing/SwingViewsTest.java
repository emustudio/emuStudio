/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.SplitWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.ComboField;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Toggle;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Draws window content without a window, so it runs headless too.
 */
public class SwingViewsTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final WindowWidget window = (WindowWidget) new PluginWindows(Display.NONE).window("w");
    private ContainerView content;

    @After
    public void tearDown() throws Exception {
        if (content != null) {
            OnSwing.run(content::dispose);
        }
    }

    @Test
    public void testLabelsOfControlsHaveTheirOwnColumn() throws Exception {
        window.textField("Name");
        window.label("Note");
        JPanel panel = draw();

        OnSwing.run(() -> {
            GridBagLayout layout = (GridBagLayout) panel.getLayout();
            JLabel name = label(panel, "Name");
            JTextField field = OnSwing.findOne(panel, JTextField.class);
            JLabel note = label(panel, "Note");

            assertEquals(0, layout.getConstraints(name).gridx);
            assertEquals(1, layout.getConstraints(field).gridx);
            assertEquals(0, layout.getConstraints(note).gridx);
            assertEquals(2, layout.getConstraints(note).gridwidth);
            assertSame(field, name.getLabelFor());
        });
    }

    @Test
    public void testChangesFromAnotherThreadAreDrawnInTheNextFrame() throws Exception {
        Label label = window.label("old");
        JPanel panel = draw();

        label.text("new");

        OnSwing.await("new text", () -> label(panel, "new") != null);
    }

    @Test
    public void testPanelInSwingWindowFollowsItsWidgets() throws Exception {
        Panel panel = new PluginWindows(Display.NONE).panel();
        Label label = panel.label("old");
        JComponent component = OnSwing.call(() -> SwingContent.component(panel));

        label.text("new");

        OnSwing.await("new text", () -> OnSwing.find(component, JLabel.class).get(0).getText().contains("new"));
    }

    @Test
    public void testAddedWidgetKeepsComponentsOfOthers() throws Exception {
        window.textField("Name");
        JPanel panel = draw();
        JTextField field = OnSwing.call(() -> OnSwing.findOne(panel, JTextField.class));

        window.button("Go", () -> {
        });

        OnSwing.await("button", () -> !OnSwing.find(panel, JButton.class).isEmpty());
        assertSame(field, OnSwing.call(() -> OnSwing.findOne(panel, JTextField.class)));
    }

    @Test
    public void testClearedWidgetsAreRemoved() throws Exception {
        Label label = window.label("gone");
        JPanel panel = draw();

        window.clear();
        OnSwing.await("no label", () -> label(panel, "gone") == null);
        label.text("still gone");

        OnSwing.run(() -> assertTrue(content.getChildren().isEmpty()));
        Thread.sleep(50);
        OnSwing.run(() -> assertNull(label(panel, "still gone")));
    }

    @Test
    public void testHiddenControlHidesItsLabel() throws Exception {
        TextField field = window.textField("Name");
        JPanel panel = draw();

        field.visible(false);

        OnSwing.await("hidden", () -> !OnSwing.findOne(panel, JTextField.class).isVisible());
        OnSwing.run(() -> assertFalse(label(panel, "Name").isVisible()));
    }

    @Test
    public void testDisabledSectionDisablesItsControls() throws Exception {
        Section section = window.section("Section");
        section.button("Go", () -> {
        });
        JPanel panel = draw();

        section.enabled(false);

        OnSwing.await("disabled", () -> !OnSwing.findOne(panel, JButton.class).isEnabled());
        section.enabled(true);
        OnSwing.await("enabled", () -> OnSwing.findOne(panel, JButton.class).isEnabled());
    }

    @Test
    public void testOnlySelectedTabIsShownAfterChanges() throws Exception {
        Tabs tabs = window.tabs();
        Label first = tabs.tab("First").label("one");
        tabs.tab("Second").label("two");
        JPanel panel = draw();

        first.text("changed");
        OnSwing.await("changed", () -> label(panel, "changed") != null);

        OnSwing.run(() -> {
            JTabbedPane pane = OnSwing.findOne(panel, JTabbedPane.class);
            assertTrue(pane.getComponentAt(0).isVisible());
            assertFalse(pane.getComponentAt(1).isVisible());
        });
    }

    @Test
    public void testTypedTextReachesPlugin() throws Exception {
        List<String> changes = new ArrayList<>();
        List<String> entered = new ArrayList<>();
        window.textField("Name").onChange(changes::add).onEnter(entered::add);
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTextField field = OnSwing.findOne(panel, JTextField.class);
            field.setText("abc");
            field.postActionEvent();
        });

        assertEquals(List.of("abc"), changes);
        assertEquals(List.of("abc"), entered);
    }

    @Test
    public void testWrongNumberStaysForCorrection() throws Exception {
        List<Long> changes = new ArrayList<>();
        NumberField number = window.numberField("Count", 0, 255).onChange(changes::add);
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTextField field = OnSwing.findOne(panel, JTextField.class);
            field.setText("300");
            field.postActionEvent();
            assertEquals("300", field.getText());
            assertTrue(field.getToolTipText(), field.getToolTipText().contains("between 0 and 255"));

            field.setText("0x10");
            field.postActionEvent();
            assertNull(field.getToolTipText());
        });

        assertEquals(16, number.getValue());
        assertEquals(List.of(16L), changes);
    }

    @Test
    public void testTableShowsItsTooltipOverCellsWithoutTheirOwn() throws Exception {
        window.table(new TableModel() {
            @Override
            public int getRowCount() {
                return 2;
            }

            @Override
            public int getColumnCount() {
                return 1;
            }

            @Override
            public String getColumnName(int column) {
                return "";
            }

            @Override
            public String getText(int row, int column) {
                return "x";
            }

            @Override
            public String getTooltip(int row, int column) {
                return row == 0 ? "cell help" : "";
            }
        }).tooltip("table help");
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTable table = OnSwing.findOne(panel, JTable.class);
            assertTrue(tooltipAt(table, 0).contains("cell help"));
            assertTrue(tooltipAt(table, 1).contains("table help"));
        });
    }

    private static String tooltipAt(JTable table, int row) {
        Rectangle cell = table.getCellRect(row, 0, false);
        return table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0, cell.x, cell.y + 1, 0, false));
    }

    @Test
    public void testTableShowsCellsOfModelAndEditsThem() throws Exception {
        String[] cells = {"a", "b"};
        window.table(new TableModel() {
            @Override
            public int getRowCount() {
                return 2;
            }

            @Override
            public int getColumnCount() {
                return 1;
            }

            @Override
            public String getColumnName(int column) {
                return "";
            }

            @Override
            public String getText(int row, int column) {
                return cells[row];
            }

            @Override
            public boolean isEditable(int row, int column) {
                return true;
            }

            @Override
            public void setText(int row, int column, String text) {
                if (text.isEmpty()) {
                    throw new IllegalArgumentException("Empty");
                }
                cells[row] = text;
            }
        });
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTable table = OnSwing.findOne(panel, JTable.class);
            assertEquals(2, table.getRowCount());
            assertEquals("b", table.getValueAt(1, 0));
            assertNull("No names, no header", table.getTableHeader());

            table.setValueAt("x", 1, 0);
            assertEquals("x", table.getValueAt(1, 0));
        });
    }

    @Test
    public void testMarkedCellsAreTinted() throws Exception {
        window.table(new TableModel() {
            @Override
            public int getRowCount() {
                return 1;
            }

            @Override
            public int getColumnCount() {
                return 2;
            }

            @Override
            public String getColumnName(int column) {
                return "";
            }

            @Override
            public String getText(int row, int column) {
                return "x";
            }

            @Override
            public List<Integer> getMarks(int row, int column) {
                return column == 0 ? List.of(0x0000FF) : List.of();
            }
        });
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTable table = OnSwing.findOne(panel, JTable.class);
            Color tinted = table.prepareRenderer(table.getCellRenderer(0, 0), 0, 0).getBackground();
            assertTrue(tinted.getBlue() > tinted.getRed());
            Color plain = table.prepareRenderer(table.getCellRenderer(0, 1), 0, 1).getBackground();
            assertEquals(table.getBackground(), plain);
        });
    }

    @Test
    public void testDividerMovedByUserStaysOnResizeUntilPluginMovesIt() throws Exception {
        SplitWidget split = (SplitWidget) window.splitRow();
        JPanel panel = draw();
        JSplitPane pane = OnSwing.call(() -> OnSwing.findOne(panel, JSplitPane.class));
        int divider = OnSwing.call(pane::getDividerSize);

        OnSwing.run(() -> pane.setSize(200 + divider, 100));
        OnSwing.await("divider in the middle", () -> pane.getDividerLocation() == 100);
        OnSwing.run(() -> pane.setDividerLocation(160));
        assertEquals(0.8, split.getRatio(), 0.001);

        OnSwing.run(() -> pane.setSize(400 + divider, 100));
        OnSwing.await("divider kept by the user", () -> pane.getDividerLocation() == 320);

        split.ratio(0.5);
        OnSwing.await("divider moved by the plugin", () -> pane.getDividerLocation() == 200);
    }

    @Test
    public void testStackHasRoomForItsLargestHiddenWidget() throws Exception {
        Panel stack = window.stack();
        stack.label("Small");
        Label large = stack.label("Large\npage\nwhich is much wider");
        JPanel panel = draw();
        Dimension both = OnSwing.call(panel::getPreferredSize);

        large.visible(false);
        OnSwing.await("large page hidden", () -> OnSwing.find(panel, JLabel.class).stream()
                .anyMatch(label -> !label.isVisible()));

        assertEquals(both.width, (int) OnSwing.call(() -> panel.getPreferredSize().width));
        assertTrue(OnSwing.call(() -> panel.getPreferredSize().height) > 2 * OnSwing.call(
                () -> label(panel, "Small").getPreferredSize().height
        ));
    }

    @Test
    public void testOnlyGrowingWidgetsShrinkInNarrowWindow() throws Exception {
        Panel row = window.row().grow();
        row.listBox(List.of("first plugin", "second plugin"));
        row.scroll().grow().label("Text which needs much more room than the narrow window has");
        JPanel panel = draw();

        OnSwing.run(() -> {
            JList<?> list = OnSwing.findOne(panel, JList.class);
            Component scroll = SwingUtilities.getAncestorOfClass(JScrollPane.class, list);
            int width = scroll.getPreferredSize().width;
            panel.setSize(width + 50, panel.getPreferredSize().height);
            layout(panel);
            assertEquals(width, scroll.getWidth());
        });
    }

    @Test
    public void testDisabledItemCannotBeChosen() throws Exception {
        List<String> chosen = new ArrayList<>();
        Choice<String> choice = window.choice("Drive", List.of("A", "B", "C")).itemEnabled(drive -> !drive.equals("B"))
                .onChange(chosen::add);
        JPanel panel = draw();

        OnSwing.run(() -> {
            JComboBox<?> combo = OnSwing.findOne(panel, JComboBox.class);
            combo.setSelectedIndex(1);
        });
        OnSwing.await("choice returned to A", () -> OnSwing.findOne(panel, JComboBox.class).getSelectedIndex() == 0);
        assertEquals(List.of(), chosen);

        OnSwing.run(() -> OnSwing.findOne(panel, JComboBox.class).setSelectedIndex(2));
        assertEquals(List.of("C"), chosen);
        assertEquals("C", choice.getSelected().orElseThrow());
    }

    @Test
    public void testTextOfComboFieldIsTypedOrOffered() throws Exception {
        ComboField baud = window.comboField("Baud", List.of("9600", "19200"));
        JPanel panel = draw();

        OnSwing.run(() -> {
            JComboBox<?> combo = OnSwing.findOne(panel, JComboBox.class);
            ((JTextField) combo.getEditor().getEditorComponent()).setText("300");
        });
        assertEquals("300", baud.getText());

        OnSwing.run(() -> OnSwing.findOne(panel, JComboBox.class).setSelectedIndex(1));
        assertEquals("19200", baud.getText());
    }

    @Test
    public void testEveryWidgetIsDrawnWithoutErrors() throws Exception {
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(
                org.slf4j.Logger.ROOT_LOGGER_NAME
        );
        ListAppender<ILoggingEvent> errors = new ListAppender<>();
        errors.start();
        logger.addAppender(errors);
        try {
            WindowWidget demo = (WindowWidget) DemoWindow.build(new PluginWindows(new SwingDisplay()));
            OnSwing.run(() -> {
                content = new ContainerView(demo, new FrameScheduler());
                content.start(null);
                JPanel panel = (JPanel) content.component();
                panel.setSize(panel.getPreferredSize());
                panel.doLayout();
                assertEquals(4, OnSwing.findOne(panel, JTabbedPane.class).getTabCount());
                assertEquals(1, OnSwing.find(panel, JTable.class).size());
            });
            Thread.sleep(100);
            OnSwing.run(() -> {
            });
        } finally {
            logger.detachAppender(errors);
        }
        assertEquals(List.of(), errors.list.stream()
                .filter(e -> e.getLevel().isGreaterOrEqual(Level.WARN))
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.toList()));
    }

    @Test
    public void testPictureOpensAtWholeScaleNearestToPreferredWidth() throws Exception {
        WindowWidget screens = (WindowWidget) new PluginWindows(new SwingDisplay()).window("Screen");
        screens.pixelScreen(320, 256);
        JPanel panel = draw(screens);

        OnSwing.await("picture enlarged twice", () -> OnSwing.find(panel, JComponent.class).stream()
                .anyMatch(c -> c instanceof SwingDisplay.KeyTarget && new Dimension(640, 512).equals(c.getPreferredSize())));
    }

    @Test
    public void testPixelsFillAreaOfScaledPicture() throws Exception {
        WindowWidget screens = (WindowWidget) new PluginWindows(new SwingDisplay()).window("Screen");
        PixelScreen screen = screens.pixelScreen(2, 1).background(picture(200, 100), 100, 10, 80, 80);
        screen.draw(new int[]{0xFF0000, 0x0000FF});
        JPanel panel = draw(screens);

        OnSwing.run(() -> {
            JComponent component = findScreen(panel);
            BufferedImage drawn = paint(component, 400, 400);

            assertEquals("picture", Color.GREEN.getRGB(), drawn.getRGB(196, 200));
            assertEquals("above the picture", UIManager.getColor("Panel.background").getRGB(), drawn.getRGB(20, 90));
            assertEquals("upper left corner", Color.RED.getRGB(), drawn.getRGB(202, 122));
            assertEquals("lower right corner", Color.BLUE.getRGB(), drawn.getRGB(357, 277));
            assertEquals("right of the area", Color.GREEN.getRGB(), drawn.getRGB(363, 200));
        });
    }

    @Test
    public void testKnobsAndLampsOfPicture() throws Exception {
        List<Object> changes = new ArrayList<>();
        WindowWidget screens = (WindowWidget) new PluginWindows(new SwingDisplay()).window("Screen");
        PixelScreen screen = screens.pixelScreen(1, 1).background(picture(200, 100), 100, 10, 80, 80);
        screen.knob("Contrast", 20, 50, 10, changes::add)
                .knobSwitch("Power", 60, 50, 10, on -> {
                    changes.add(on);
                    screen.lamp(60, 20, 5, on);
                });
        JPanel panel = draw(screens);

        OnSwing.run(() -> {
            JComponent component = findScreen(panel);
            component.setSize(400, 200);

            component.dispatchEvent(mouse(component, MouseEvent.MOUSE_PRESSED, 40, 100));
            component.dispatchEvent(mouse(component, MouseEvent.MOUSE_DRAGGED, 40, 85));
            component.dispatchEvent(mouse(component, MouseEvent.MOUSE_DRAGGED, 40, -900));
            component.dispatchEvent(mouse(component, MouseEvent.MOUSE_RELEASED, 40, -900));
            component.dispatchEvent(new MouseWheelEvent(component, MouseEvent.MOUSE_WHEEL, 0, 0, 40, 100, 0, false,
                    MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 1));
            component.dispatchEvent(mouse(component, MouseEvent.MOUSE_PRESSED, 120, 100));
            assertEquals(List.of(60, 100, 95, false), changes);
            assertEquals("Contrast: 95 %", component.getToolTipText(mouse(component, MouseEvent.MOUSE_MOVED, 40, 100)));
        });
        OnSwing.await("dark lamp", () -> new Color(paint(findScreen(panel), 400, 200).getRGB(120, 40)).getGreen() < 100);

        OnSwing.run(() -> findScreen(panel).dispatchEvent(mouse(findScreen(panel), MouseEvent.MOUSE_PRESSED, 120, 100)));
        OnSwing.await("lamp on", () -> paint(findScreen(panel), 400, 200).getRGB(120, 40) == Color.GREEN.getRGB());
    }

    @Test
    public void testTextIsInAreaOfScaledPicture() throws Exception {
        TextScreen screen = window.textScreen(2, 2).background(picture(200, 100), 100, 10, 80, 80);
        screen.cursorVisible(false);
        screen.put(0, 0, ' ', TextAttributes.DEFAULT.withBackground(0xFF0000));
        JPanel panel = draw();

        OnSwing.run(() -> {
            JComponent component = findScreen(panel);
            assertEquals(new Dimension(200, 100), component.getPreferredSize());

            // Twice as large picture, with 100 free pixels above and below it
            BufferedImage drawn = paint(component, 400, 400);

            assertEquals("picture", Color.GREEN.getRGB(), drawn.getRGB(20, 120));
            assertEquals("above the picture", UIManager.getColor("Panel.background").getRGB(), drawn.getRGB(20, 90));
            assertEquals("bottom of the first row", Color.RED.getRGB(), drawn.getRGB(276, 196));
            assertEquals("second row", Color.BLACK.getRGB(), drawn.getRGB(276, 204));
            assertEquals("second column", Color.BLACK.getRGB(), drawn.getRGB(284, 196));
        });
    }

    @Test
    public void testTilesFillPanelEquallyAndHiddenOnesTakeNoPlace() throws Exception {
        Panel tiles = window.tiles(3).gap(4);
        for (String text : List.of("a", "hidden", "a much longer text", "c", "d")) {
            tiles.button(text, () -> {
            }).visible(!text.equals("hidden"));
        }
        JPanel panel = draw();

        OnSwing.run(() -> {
            List<JButton> buttons = OnSwing.find(panel, JButton.class);
            assertEquals(List.of("a", "a much longer text", "c", "d"),
                    buttons.stream().map(AbstractButton::getText).collect(Collectors.toList()));
            Container parent = buttons.get(0).getParent();
            parent.setSize(300, 64);
            parent.doLayout();

            // 292 pixels for three tiles; one of them gets the pixel which remains
            assertEquals(0, buttons.get(0).getX());
            assertEquals(300, buttons.get(2).getX() + buttons.get(2).getWidth());
            for (int i = 0; i < 3; i++) {
                assertEquals(97, buttons.get(i).getWidth(), 1);
            }
            assertEquals(new Rectangle(0, 34, buttons.get(0).getWidth(), 30), buttons.get(3).getBounds());
        });
    }

    @Test
    public void testTextsInColoredPanelHaveItsColor() throws Exception {
        Panel colored = window.column().colors(0x102030, 0xF0E0D0);
        colored.row().label("Inside");
        colored.row().lamp("Lamp");
        window.label("Outside");
        JPanel panel = draw();

        OnSwing.run(() -> {
            assertEquals(new Color(0xF0E0D0), label(panel, "Inside").getForeground());
            assertEquals(new Color(0xF0E0D0), label(panel, "Lamp").getForeground());
            assertEquals(UIManager.getColor("Label.foreground"), label(panel, "Outside").getForeground());
        });
    }

    @Test
    public void testPicturesOfLampAndToggleButtonFollowTheirState() throws Exception {
        URL off = picture("off.png", Color.BLACK);
        URL on = picture("on.png", Color.RED);
        Lamp lamp = window.lamp("Lamp").images(off, on);
        Toggle toggle = window.toggleButton("15").icon(off, on);
        JPanel panel = draw();
        JLabel lampLabel = OnSwing.call(() -> label(panel, "Lamp"));
        JToggleButton button = OnSwing.call(() -> OnSwing.findOne(panel, JToggleButton.class));
        assertEquals(Color.BLACK.getRGB(), (int) OnSwing.call(() -> color(lampLabel.getIcon())));

        lamp.on(true);

        OnSwing.await("lit lamp", () -> color(lampLabel.getIcon()) == Color.RED.getRGB());
        OnSwing.run(() -> {
            assertEquals(Color.BLACK.getRGB(), color(button.getIcon()));
            assertEquals(Color.RED.getRGB(), color(button.getSelectedIcon()));
            button.doClick(0);
        });
        assertTrue(toggle.isOn());
    }

    private URL picture(String name, Color color) throws Exception {
        BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        Graphics graphics = image.getGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, 8, 8);
        graphics.dispose();
        File file = temporaryFolder.newFile(name);
        ImageIO.write(image, "png", file);
        return file.toURI().toURL();
    }

    private static int color(Icon icon) {
        BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_RGB);
        icon.paintIcon(new JLabel(), image.getGraphics(), 0, 0);
        return image.getRGB(icon.getIconWidth() / 2, icon.getIconHeight() / 2);
    }

    private JPanel draw() throws Exception {
        return draw(window);
    }

    private JPanel draw(WindowWidget drawn) throws Exception {
        return OnSwing.call(() -> {
            content = new ContainerView(drawn, new FrameScheduler());
            content.start(null);
            return (JPanel) content.component();
        });
    }

    private static void layout(Container root) {
        root.doLayout();
        for (Component child : root.getComponents()) {
            if (child instanceof Container) {
                layout((Container) child);
            }
        }
    }

    private static JLabel label(Container root, String text) {
        for (JLabel label : OnSwing.find(root, JLabel.class)) {
            if (text.equals(label.getText())) {
                return label;
            }
        }
        return null;
    }

    /**
     * @return green PNG picture
     */
    private URL picture(int width, int height) throws IOException {
        BufferedImage green = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics graphics = green.getGraphics();
        graphics.setColor(Color.GREEN);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        File file = temporaryFolder.newFile("case.png");
        ImageIO.write(green, "png", file);
        return file.toURI().toURL();
    }

    private static JComponent findScreen(JPanel panel) {
        return OnSwing.find(panel, JComponent.class).stream()
                .filter(c -> c instanceof SwingDisplay.KeyTarget).findFirst().orElseThrow();
    }

    private static BufferedImage paint(JComponent component, int width, int height) {
        component.setSize(width, height);
        BufferedImage drawn = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        component.paint(drawn.getGraphics());
        return drawn;
    }

    private static MouseEvent mouse(JComponent component, int id, int x, int y) {
        return new MouseEvent(component, id, 0, InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1);
    }
}
