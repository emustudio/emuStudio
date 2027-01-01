/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import net.emustudio.application.Palette;
import net.emustudio.application.ui.CellsModel;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.GridModel;
import net.emustudio.application.ui.LabelWidget;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.SplitWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.ComboField;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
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
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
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
    public void testExplanationIsCloseToTheWidgetAboveAndStartsAtItsText() throws Exception {
        Panel column = window.column().gap(20);
        column.textField("Name");
        ((LabelWidget) column.label("About name")).explainAbove();
        column.toggle("Enabled");
        ((LabelWidget) column.label("About enabled")).explainAbove();
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTextField field = OnSwing.findOne(panel, JTextField.class);
            GridBagLayout layout = (GridBagLayout) field.getParent().getLayout();
            JCheckBox toggle = OnSwing.findOne(panel, JCheckBox.class);
            Insets aboutName = layout.getConstraints(label(panel, "About name")).insets;
            Insets aboutToggle = layout.getConstraints(label(panel, "About enabled")).insets;

            assertEquals(20, layout.getConstraints(toggle).insets.top);
            assertTrue(aboutName.top < 6);
            assertEquals(0, aboutName.left);
            assertTrue(aboutToggle.top < 6);
            int textWidth = toggle.getFontMetrics(toggle.getFont()).stringWidth("Enabled");
            assertEquals(
                    toggle.getPreferredSize().width - textWidth - toggle.getInsets().right, aboutToggle.left, 1
            );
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
        window.table(new CellsModel(2, List.of(Column.of("")), (row, column) ->
                Cell.of("x").tooltip(row == 0 ? "cell help" : ""))).tooltip("table help");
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
        window.table(new CellsModel(2, List.of(Column.of("")), (row, column) -> Cell.of(cells[row]).editable()))
                .onEdit((row, column, text) -> cells[row] = text);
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
    public void testColumnWithLengthIsResizedByUserAndOnlyOthersShareFreeSpace() throws Exception {
        window.table(new CellsModel(1, List.of(Column.of("A").length(5), Column.of("B")), (row, column) -> Cell.of("x")));
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTable table = OnSwing.findOne(panel, JTable.class);
            TableColumn column = table.getColumnModel().getColumn(0);
            resize(table, 400);
            int usual = column.getWidth();
            resize(table, 600);
            assertEquals(usual, column.getWidth());

            dragEdge(table, column, 100);
            assertEquals(usual + 100, column.getWidth());
            resize(table, 800);
            assertEquals("The width set by the user stays", usual + 100, column.getWidth());
            assertEquals(800, table.getColumnModel().getTotalColumnWidth());
            resize(table, usual + 50);
            assertTrue("The other column stays visible", column.getWidth() < usual + 50);

            resize(table, 800);
            dragEdge(table, column, 20 - column.getWidth());
            resize(table, 600);
            assertEquals(20, column.getWidth());
        });
    }

    @Test
    public void testResizedColumnTakesSpaceOnlyFromColumnsWithoutLength() throws Exception {
        List<Column> columns = List.of(
                Column.of("A").length(5), Column.of("B"), Column.of("C").length(5), Column.of("D").length(5)
        );
        window.table(new CellsModel(1, columns, (row, column) -> Cell.of("x")));
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTable table = OnSwing.findOne(panel, JTable.class);
            TableColumn a = table.getColumnModel().getColumn(0);
            TableColumn b = table.getColumnModel().getColumn(1);
            TableColumn c = table.getColumnModel().getColumn(2);
            TableColumn d = table.getColumnModel().getColumn(3);
            resize(table, 600);
            int usual = c.getWidth();

            dragEdge(table, a, 1000);
            assertEquals("Only the free space can be taken", usual, c.getWidth());
            assertEquals(usual, d.getWidth());
            assertEquals(600, table.getColumnModel().getTotalColumnWidth());
            assertTrue("The column without a length stays visible", b.getWidth() > 0);

            dragEdge(table, a, usual - a.getWidth());
            dragEdge(table, d, 50);
            assertEquals("Space is taken also from a column on the left", usual + 50, d.getWidth());
            assertEquals(usual, a.getWidth());
            assertEquals(usual, c.getWidth());

            resize(table, 3 * usual + 20);
            assertTrue(d.getWidth() < usual + 50);
            dragEdge(table, a, -10);
            resize(table, 600);
            assertEquals(usual - 10, a.getWidth());
            assertEquals("The width narrowed by the window is not saved", usual + 50, d.getWidth());

            dragEdge(table, b, -100);
            assertEquals("Columns with a length do not take free space", usual, c.getWidth());
            assertEquals(usual + 50, d.getWidth());
        });
    }

    private static void resize(JTable table, int width) {
        table.setSize(width, 100);
        table.doLayout();
    }

    private static void dragEdge(JTable table, TableColumn column, int dx) {
        JTableHeader header = table.getTableHeader();
        header.setSize(table.getWidth(), 20);
        int edge = header.getHeaderRect(table.getColumnModel().getColumnIndex(column.getIdentifier())).x + column.getWidth() - 1;
        header.dispatchEvent(new MouseEvent(
                header, MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON1_DOWN_MASK, edge, 5, 1, false, MouseEvent.BUTTON1
        ));
        header.dispatchEvent(new MouseEvent(
                header, MouseEvent.MOUSE_DRAGGED, 0, InputEvent.BUTTON1_DOWN_MASK, edge + dx, 5, 0, false
        ));
        table.doLayout();
        header.dispatchEvent(new MouseEvent(
                header, MouseEvent.MOUSE_RELEASED, 0, 0, edge + dx, 5, 1, false, MouseEvent.BUTTON1
        ));
    }

    @Test
    public void testMarkedCellsAreTinted() throws Exception {
        window.table(new CellsModel(1, List.of(Column.of(""), Column.of("")), (row, column) ->
                Cell.of("x").marks(column == 0 ? List.of(0x0000FF) : List.of())));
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
    public void testFirstLayoutKeepsDividerRatioOfPlugin() throws Exception {
        SplitWidget split = (SplitWidget) window.splitRow();
        split.ratio(0.5);
        split.getFirst().label("Much wider than the other panel");
        split.getSecond().label("x");
        JPanel panel = draw();
        JSplitPane pane = OnSwing.call(() -> OnSwing.findOne(panel, JSplitPane.class));
        int divider = OnSwing.call(pane::getDividerSize);

        OnSwing.run(() -> {
            pane.setSize(600 + divider, 100);
            pane.doLayout();
            // Swing places the divider here, before the event about the new size
            pane.paint(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB).getGraphics());
        });
        OnSwing.await("divider in the middle", () -> pane.getDividerLocation() == 300);
        assertEquals(0.5, split.getRatio(), 0.001);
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
    public void testAllWidgetsOfStackStartAtItsTop() throws Exception {
        Panel stack = window.stack();
        stack.label("First").visible(false);
        stack.label("Second");
        JPanel panel = draw();

        assertEquals(0, (int) OnSwing.call(() -> {
            JLabel second = label(panel, "Second");
            Container parent = second.getParent();
            parent.setSize(parent.getPreferredSize());
            parent.doLayout();
            return second.getY();
        }));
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
    public void testMoreItemsCanBeSelectedAndCopied() throws Exception {
        ListBox<String> files = window.listBox(List.of("a", "b", "c")).format(name -> name + ".com").multiSelect();
        JPanel panel = draw();
        JList<?> list = OnSwing.call(() -> OnSwing.findOne(panel, JList.class));

        OnSwing.run(() -> list.setSelectedIndices(new int[]{0, 2}));
        assertEquals(List.of("a", "c"), files.getAllSelected());
        Clipboard clipboard = new Clipboard("test");
        OnSwing.run(() -> list.getTransferHandler().exportToClipboard(list, clipboard, TransferHandler.COPY));
        assertEquals("a.com\nc.com", clipboard.getData(DataFlavor.stringFlavor));

        files.items(List.of("b", "c", "d", "a"));
        assertEquals(List.of("c", "a"), files.getAllSelected());
        OnSwing.run(() -> { // the scheduler has drawn the new items
        });
    }

    @Test
    public void testLongItemDoesNotMakeListWider() throws Exception {
        String name = "very long name of a file ".repeat(20);
        window.listBox(List.of(name)).grow();
        JPanel panel = draw();

        OnSwing.run(() -> {
            JList<?> list = OnSwing.findOne(panel, JList.class);
            assertTrue(list.getPreferredScrollableViewportSize().width < list.getPreferredSize().width / 2);
            panel.setSize(200, 100);
            layout(panel);
            Rectangle cell = list.getCellBounds(0, 0);
            assertEquals(list.getParent().getWidth(), cell.width);
            assertEquals(name, list.getToolTipText(mouse(list, MouseEvent.MOUSE_MOVED, cell)));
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
    public void testTextIsInAreaOfScaledPicture() throws Exception {
        BufferedImage green = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        Graphics graphics = green.getGraphics();
        graphics.setColor(Color.GREEN);
        graphics.fillRect(0, 0, 200, 100);
        graphics.dispose();
        File file = temporaryFolder.newFile("case.png");
        ImageIO.write(green, "png", file);

        TextScreen screen = window.image(file.toURI().toURL()).textScreen(Area.rectangle(100, 10, 80, 80), 2, 2);
        screen.cursorVisible(false);
        screen.put(0, 0, ' ', TextAttributes.DEFAULT.withBackground(0xFF0000));
        JPanel panel = draw();

        OnSwing.run(() -> {
            JComponent component = OnSwing.findOne(panel, JLabel.class);
            assertEquals(new Dimension(200, 100), component.getPreferredSize());

            // Twice as large picture, with 100 free pixels above and below it
            component.setSize(400, 400);
            component.doLayout();
            BufferedImage drawn = new BufferedImage(400, 400, BufferedImage.TYPE_INT_RGB);
            Graphics around = drawn.getGraphics();
            around.setColor(UIManager.getColor("Panel.background"));
            around.fillRect(0, 0, 400, 400);
            component.paint(drawn.getGraphics());

            assertEquals("picture", Color.GREEN.getRGB(), drawn.getRGB(20, 120));
            assertEquals("above the picture", UIManager.getColor("Panel.background").getRGB(), drawn.getRGB(20, 90));
            assertEquals("bottom of the first row", Color.RED.getRGB(), drawn.getRGB(276, 196));
            assertEquals("second row", Color.BLACK.getRGB(), drawn.getRGB(276, 204));
            assertEquals("second column", Color.BLACK.getRGB(), drawn.getRGB(284, 196));
        });
    }

    @Test
    public void testThinStrokesOfPluginFontAreClear() throws Exception {
        URL font = new File("../plugins/device/adm3A-terminal/src/main/resources/net/emustudio/plugins/device/adm3a/adm-3a.ttf")
                .toURI().toURL();
        TextScreen screen = window.image(picture("black.png", 200, 100, Color.BLACK))
                .textScreen(Area.rectangle(0, 0, 200, 100), 3, 1).font(font);
        screen.cursorVisible(false);
        screen.put(1, 0, 'Y', TextAttributes.DEFAULT.withForeground(0xFFFFFF));
        JPanel panel = draw();

        OnSwing.run(() -> {
            JComponent component = OnSwing.findOne(panel, JLabel.class);
            component.setSize(200, 100);
            component.doLayout();
            BufferedImage drawn = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
            component.paint(drawn.getGraphics());

            List<Integer> brightest = new ArrayList<>();
            for (int y = 0; y < 100; y++) {
                int row = 0;
                for (int x = 0; x < 200; x++) {
                    row = Math.max(row, drawn.getRGB(x, y) & 0xFF);
                }
                if (row > 0) {
                    brightest.add(row);
                }
            }
            // Edge rows are covered only partially
            List<Integer> inside = brightest.subList(1, brightest.size() - 1);
            assertTrue("height of the character", inside.size() >= 12);
            assertTrue("brightness of rows " + brightest, inside.stream().allMatch(row -> row > 200));
        });
    }

    @Test
    public void testBlocksOfPluginFontAreConnected() throws Exception {
        URL font = new File("../plugins/device/adm3A-terminal/src/main/resources/net/emustudio/plugins/device/adm3a/adm-3a.ttf")
                .toURI().toURL();
        TextScreen screen = window.image(picture("black.png", 200, 100, Color.BLACK))
                .textScreen(Area.rectangle(0, 0, 200, 66), 3, 3).font(font);
        screen.cursorVisible(false);
        for (int row = 0; row < 3; row++) {
            screen.put(1, row, '\u2588', TextAttributes.DEFAULT.withForeground(0xFFFFFF));
        }
        JPanel panel = draw();

        OnSwing.run(() -> {
            JComponent component = OnSwing.findOne(panel, JLabel.class);
            component.setSize(200, 100);
            component.doLayout();
            BufferedImage drawn = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
            component.paint(drawn.getGraphics());
            for (int y = 1; y < 65; y++) {
                assertEquals("row " + y, Color.WHITE.getRGB(), drawn.getRGB(100, y));
            }
        });
    }

    @Test
    public void testPartsOfPictureWithScreenAreUsedByMouse() throws Exception {
        List<Integer> contrast = new CopyOnWriteArrayList<>();
        List<Boolean> power = new CopyOnWriteArrayList<>();
        WindowWidget screens = (WindowWidget) new PluginWindows(new SwingDisplay()).window("Screen");
        Image monitor = screens.image(picture("monitor.png", 400, 200, Color.GREEN));
        Lamp lamp = monitor.lamp(Area.circle(350, 100, 10), "Power");
        monitor.slider(Area.circle(300, 50, 10), "Contrast", 0, 100).value(50).onChange(contrast::add);
        monitor.toggle(Area.circle(300, 150, 10), "Power").on(true).onChange(power::add);
        PixelScreen screen = monitor.pixelScreen(Area.rectangle(100, 20, 160, 160), 2, 2);
        screen.draw(new int[]{0xFF0000, 0, 0, 0});
        JPanel panel = draw(screens);

        JComponent component = OnSwing.call(() -> (JComponent) keyTarget(panel).getParent());
        OnSwing.run(() -> {
            // Twice as small picture, with 50 free pixels above and below it
            component.setSize(200, 200);
            component.doLayout();
            BufferedImage drawn = painted(component);
            assertEquals("monitor", Color.GREEN.getRGB(), drawn.getRGB(20, 100));
            assertEquals("first pixel", Color.RED.getRGB(), drawn.getRGB(60, 70));
            assertEquals("second pixel", Color.BLACK.getRGB(), drawn.getRGB(100, 70));
            assertNotEquals("dark lamp", Color.GREEN.getRGB(), drawn.getRGB(175, 100));

            JComponent knob = partAt(component, 150, 75);
            assertEquals("Contrast", knob.getToolTipText());
            drag(knob, 7, 7, 0, -30);
            assertEquals(List.of(70), contrast);
            drag(knob, 7, 7, 0, 1000);
            assertEquals(List.of(70, 0), contrast);
            knob.dispatchEvent(new MouseWheelEvent(
                    knob, MouseEvent.MOUSE_WHEEL, 0, 0, 7, 7, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -1
            ));
            assertEquals(List.of(70, 0, 8), contrast);

            JComponent powerSwitch = partAt(component, 150, 125);
            click(powerSwitch);
            click(powerSwitch);
            assertEquals(List.of(false, true), power);
            assertSame("no part", component, partAt(component, 20, 100));
        });

        lamp.on(true);
        OnSwing.await("lit lamp", () -> painted(component).getRGB(175, 100) == Color.GREEN.getRGB());
    }

    @Test
    public void testPartsOfPictureHaveItsStates() throws Exception {
        List<String> events = new CopyOnWriteArrayList<>();
        Image keyboard = window.image(picture("keys.png", 200, 100, Color.GREEN)).size(100, 50)
                .state(Image.State.HOVERED, picture("hovered.png", 200, 100, Color.BLUE))
                .state(Image.State.PRESSED, picture("pressed.png", 200, 100, Color.RED));
        Button keyA = keyboard.button(Area.rectangle(0, 0, 100, 100), "A", () -> events.add("A clicked"))
                .onPress(down -> events.add("A " + down));
        Toggle keyShift = keyboard.toggle(Area.rectangle(100, 0, 100, 100), "Shift")
                .onChange(down -> events.add("Shift " + down));
        JPanel panel = draw();

        JComponent component = (JComponent) OnSwing.call(() -> OnSwing.findOne(panel, JToggleButton.class).getParent());
        OnSwing.run(() -> {
            assertEquals(new Dimension(100, 50), component.getPreferredSize());
            component.setSize(100, 50);
            component.doLayout();
            AbstractButton a = (AbstractButton) component.getComponent(0);
            AbstractButton shift = (AbstractButton) component.getComponent(1);
            assertEquals(new Rectangle(50, 0, 50, 50), shift.getBounds());
            assertEquals("A", a.getAccessibleContext().getAccessibleName());

            a.getModel().setRollover(true);
            assertEquals("key under the mouse", Color.BLUE.getRGB(), painted(component).getRGB(25, 25));
            a.dispatchEvent(new MouseEvent(a, MouseEvent.MOUSE_PRESSED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
            assertEquals(List.of("A true"), events);
            assertEquals("pressed key", Color.RED.getRGB(), painted(component).getRGB(25, 25));
            assertEquals("other key", Color.GREEN.getRGB(), painted(component).getRGB(75, 25));
            a.dispatchEvent(new MouseEvent(a, MouseEvent.MOUSE_RELEASED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
            assertEquals(List.of("A true", "A clicked", "A false"), events);
            a.getModel().setRollover(false);

            events.clear();
            shift.doClick(0);
            assertEquals(List.of("Shift true"), events);
            assertEquals("locked key", Color.RED.getRGB(), painted(component).getRGB(75, 25));
        });

        keyShift.on(false);
        OnSwing.await("released key", () -> painted(component).getRGB(75, 25) == Color.GREEN.getRGB());
        assertEquals("the program is not told about its own change", 1, events.size());

        keyA.pressed(true);
        OnSwing.await("key pressed by the program", () -> painted(component).getRGB(25, 25) == Color.RED.getRGB());
        keyA.pressed(false);
        OnSwing.await("key released by the program", () -> painted(component).getRGB(25, 25) == Color.GREEN.getRGB());

        keyShift.pressed(true);
        OnSwing.await("key pressed by the program", () -> painted(component).getRGB(75, 25) == Color.RED.getRGB());
        assertFalse("it only looks pressed", keyShift.isOn());
        OnSwing.run(() -> {
            AbstractButton shift = (AbstractButton) component.getComponent(1);
            shift.doClick(0);
            assertEquals("a click locks also a key pressed by the program", "Shift true", events.get(1));
            shift.doClick(0);
            assertEquals("Shift false", events.get(2));
            assertEquals("still pressed by the program", Color.RED.getRGB(), painted(component).getRGB(75, 25));
        });
        keyShift.pressed(false);
        OnSwing.await("key released by the program", () -> painted(component).getRGB(75, 25) == Color.GREEN.getRGB());
        assertEquals(3, events.size());
    }

    @Test
    public void testOnlyScreensStayWithoutPicture() throws Exception {
        URL url = picture("case.png", 200, 100, Color.GREEN);
        Image image = window.image(url);
        TextScreen screen = image.textScreen(Area.rectangle(100, 0, 100, 100), 2, 2);
        screen.cursorVisible(false);
        image.button(Area.rectangle(0, 0, 50, 50), "Reset", () -> {
        });
        JPanel panel = draw();
        JComponent picture = OnSwing.call(() -> OnSwing.findOne(panel, JLabel.class));
        assertEquals(new Dimension(200, 100), OnSwing.call(picture::getPreferredSize));

        image.noImage();
        OnSwing.await("size of the text", () -> picture.getPreferredSize().equals(keyTarget(panel).getPreferredSize()));
        OnSwing.run(() -> {
            picture.setSize(picture.getPreferredSize());
            picture.doLayout();
            assertEquals(new Rectangle(picture.getSize()), keyTarget(panel).getBounds());
            assertEquals(new Dimension(), OnSwing.findOne(panel, JButton.class).getSize());
        });

        image.image(url);
        OnSwing.await("picture", () -> picture.getPreferredSize().equals(new Dimension(200, 100)));
    }

    @Test
    public void testHeldButtonIsReleasedWhenItsWindowCloses() throws Exception {
        List<String> events = new CopyOnWriteArrayList<>();
        window.button("Fire", () -> events.add("clicked")).onPress(down -> events.add("held " + down));
        JPanel panel = draw();

        OnSwing.run(() -> {
            JButton button = OnSwing.findOne(panel, JButton.class);
            button.setSize(50, 20);
            button.getModel().setArmed(true);
            button.getModel().setPressed(true);
            content.dispose();
        });

        assertEquals(List.of("held true", "held false"), events);
    }

    @Test
    public void testGrowingPicturesBelowEachOtherAreScaledEqually() throws Exception {
        WindowWidget pictures = (WindowWidget) new PluginWindows(new SwingDisplay()).window("Pictures");
        pictures.image(picture("monitor.png", 400, 200, Color.GREEN)).grow()
                .pixelScreen(Area.rectangle(0, 0, 400, 200), 400, 200);
        pictures.image(picture("keys.png", 800, 200, Color.BLUE)).size(400, 100).grow();
        JPanel panel = draw(pictures);

        OnSwing.run(() -> {
            for (double scale : new double[]{0.5, 1, 2}) {
                panel.setSize(1000, (int) (300 * scale) + ContainerView.GAP);
                panel.doLayout();
                List<JLabel> shown = OnSwing.find(panel, JLabel.class);
                assertEquals("monitor", 200 * scale, shown.get(0).getHeight(), 1);
                assertEquals("keyboard", 100 * scale, shown.get(1).getHeight(), 1);
            }
        });
    }

    @Test
    public void testLinesOfCellStayInsideItOnScaledDisplay() throws Exception {
        TextAttributes red = TextAttributes.DEFAULT.withForeground(0xFF0000)
                .withEffects(TextAttributes.Effect.UNDERLINE, TextAttributes.Effect.STRIKETHROUGH);
        TextScreen screen = window.textScreen(3, 3);
        screen.put(1, 1, ' ', red);
        screen.cursor(1, 1);
        JPanel panel = draw();

        OnSwing.run(() -> {
            JComponent component = OnSwing.find(panel, JComponent.class).stream()
                    .filter(c -> c instanceof SwingDisplay.KeyTarget).findFirst().orElseThrow();
            Dimension size = component.getPreferredSize();
            component.setSize(size);
            BufferedImage drawn = new BufferedImage(2 * size.width, 2 * size.height, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = drawn.createGraphics();
            graphics.scale(2, 2);
            component.paint(graphics);
            graphics.dispose();

            Rectangle lines = new Rectangle(-1, -1);
            for (int y = 0; y < drawn.getHeight(); y++) {
                for (int x = 0; x < drawn.getWidth(); x++) {
                    if (drawn.getRGB(x, y) == Color.RED.getRGB()) {
                        lines.add(new Rectangle(x, y, 1, 1));
                    }
                }
            }
            // The text has a padding of 4 around 3 x 3 cells
            int width = (size.width - 8) / 3;
            int height = (size.height - 8) / 3;
            assertEquals(new Rectangle(2 * (4 + width), 2 * (4 + height), 2 * width, 2 * height), lines);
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

    @Test
    public void testRowTitlesOfGridAreBesideValues() throws Exception {
        GridModel model = new GridModel();
        Table table = window.table(model).onEdit(model::edit).style(Style.MONOSPACE);
        List<String> selected = new ArrayList<>();
        table.onSelect((row, column) -> selected.add(row + "," + column));
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTable values = values(panel);
            JTable titles = OnSwing.find(panel, JTable.class).stream().filter(t -> t != values).findFirst().orElseThrow();

            assertEquals("C1", values.getColumnName(0));
            assertEquals("a", values.getValueAt(0, 0));
            assertEquals("r1", titles.getValueAt(1, 0));

            values.changeSelection(1, 0, false, false);
            values.setValueAt("x", 1, 0);
        });

        assertEquals("1,1", selected.get(selected.size() - 1));
        assertEquals(1, table.getSelectedColumn());
        assertEquals("x", model.values[1][1]);

        table.select(0, 2);
        OnSwing.await("selected value", () -> values(panel).getSelectedRow() == 0 && values(panel).getSelectedColumn() == 1);
    }

    @Test
    public void testCellWithChoicesIsEditedInComboBox() throws Exception {
        GridModel model = new GridModel();
        model.choices = List.of("a", "x");
        window.table(model).onEdit(model::edit).style(Style.MONOSPACE);
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTable values = values(panel);
            assertTrue(values.editCellAt(0, 0));
            JComboBox<?> combo = (JComboBox<?>) values.getEditorComponent();
            assertFalse(combo.isEditable());
            assertEquals("a", combo.getSelectedItem());

            combo.setSelectedItem("x");
            assertFalse(values.isEditing());
        });
        assertEquals("x", model.values[0][1]);
    }

    @Test
    public void testTextWhichIsNotAmongChoicesIsKeptUntilUserChooses() throws Exception {
        GridModel model = new GridModel();
        model.choices = List.of("x", "y");
        window.table(model).onEdit(model::edit).style(Style.MONOSPACE);
        JPanel panel = draw();

        OnSwing.run(() -> {
            JTable values = values(panel);
            assertTrue(values.editCellAt(0, 0));
            assertNull(((JComboBox<?>) values.getEditorComponent()).getSelectedItem());
            values.getCellEditor().stopCellEditing();
        });
        assertEquals("a", model.values[0][1]);
    }

    @Test
    public void testCheckBoxInCellIsChangedByClickAndSpace() throws Exception {
        GridModel model = new GridModel();
        model.toggleColumn = 2;
        model.values[1][2] = "false";
        List<Integer> opened = new ArrayList<>();
        Table table = window.table(model).onEdit(model::edit).wholeRows().onOpen((row, column) -> opened.add(row));
        JPanel panel = draw();
        JTable swingTable = OnSwing.call(() -> OnSwing.findOne(panel, JTable.class));

        OnSwing.run(() -> {
            Rectangle cell = swingTable.getCellRect(1, 2, false);
            MouseEvent press = mouse(swingTable, MouseEvent.MOUSE_PRESSED, cell);
            press.consume(); // Swing would select the cell, which needs a display
            swingTable.dispatchEvent(press);
        });
        table.update(); // must not discard the click
        OnSwing.run(() -> {
            Rectangle cell = swingTable.getCellRect(1, 2, false);
            swingTable.dispatchEvent(mouse(swingTable, MouseEvent.MOUSE_RELEASED, cell));
            swingTable.dispatchEvent(mouse(swingTable, MouseEvent.MOUSE_CLICKED, cell));
        });
        assertEquals("true", model.values[1][2]);
        assertEquals(List.of(), opened);

        OnSwing.run(() -> {
            JCheckBox checkBox = (JCheckBox) swingTable.prepareRenderer(swingTable.getCellRenderer(1, 2), 1, 2);
            assertTrue(checkBox.isSelected());

            swingTable.setRowSelectionInterval(1, 1);
            Object space = swingTable.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                    .get(KeyStroke.getKeyStroke("SPACE"));
            swingTable.getActionMap().get(space).actionPerformed(null);
        });
        assertEquals("false", model.values[1][2]);
    }

    @Test
    public void testHighlightedValueOfGridHasColorOfItsStyles() throws Exception {
        GridModel model = new GridModel();
        window.table(model).onEdit(model::edit).style(Style.MONOSPACE);
        JPanel panel = draw();

        model.style = Set.of(Style.HIGHLIGHT, Style.ERROR);

        OnSwing.run(() -> {
            JTable values = values(panel);
            Component cell = values.prepareRenderer(values.getCellRenderer(0, 0), 0, 0);
            assertEquals(Palette.current().errorBackground, cell.getBackground());
            assertEquals(values.getForeground(), cell.getForeground());
        });
    }

    @Test
    public void testIconOfChoiceInToolbarReplacesItsLabel() throws Exception {
        URL icon = picture("font.png", Color.RED);
        Choice<String> choice = window.toolbar().choice("Font", List.of("small", "large"));
        JPanel panel = draw();
        JComboBox<?> combo = OnSwing.call(() -> OnSwing.findOne(panel, JComboBox.class));
        int width = OnSwing.call(() -> combo.getPreferredSize().width);
        assertNull(OnSwing.call(combo::getToolTipText));

        choice.icon(icon);

        OnSwing.await("icon", () -> "Font".equals(combo.getToolTipText()));
        OnSwing.run(() -> {
            assertNull(label(panel, "Font"));
            assertEquals("Font", combo.getAccessibleContext().getAccessibleName());
            assertTrue(combo.getPreferredSize().width > width);
            assertEquals(combo.getPreferredSize().width, combo.getMaximumSize().width);
            assertEquals(Color.RED.getRGB(), color(itemIcon(combo, -1)));
            assertNull(itemIcon(combo, 0));
        });
    }

    @SuppressWarnings("unchecked")
    private static Icon itemIcon(JComboBox<?> combo, int index) {
        ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) combo.getRenderer();
        return ((JLabel) renderer.getListCellRendererComponent(new JList<>(), "small", index, false, false)).getIcon();
    }

    @Test
    public void testEmptyLabelInToolbarHasRoomForLaterText() throws Exception {
        Label status = window.toolbar().label("");
        JPanel panel = draw();

        status.text("Found");

        OnSwing.await("text", () -> label(panel, "Found") != null);
        OnSwing.run(() -> {
            JLabel label = label(panel, "Found");
            assertEquals(label.getPreferredSize().width, label.getMaximumSize().width);
        });
    }

    private static MouseEvent mouse(Component source, int id, Rectangle cell) {
        return new MouseEvent(
                source, id, 0, 0, (int) cell.getCenterX(), (int) cell.getCenterY(), 2, false, MouseEvent.BUTTON1
        );
    }

    private static JTable values(Container root) {
        return OnSwing.find(root, JTable.class).stream().filter(t -> t.getColumnCount() == 2).findFirst().orElseThrow();
    }

    private static JComponent keyTarget(Container root) {
        return OnSwing.find(root, JComponent.class).stream()
                .filter(c -> c instanceof SwingDisplay.KeyTarget).findFirst().orElseThrow();
    }

    private static JComponent partAt(JComponent picture, int x, int y) {
        for (Component part : picture.getComponents()) {
            if (part.contains(x - part.getX(), y - part.getY())) {
                return (JComponent) part;
            }
        }
        return picture;
    }

    private static void click(Component component) {
        drag(component, component.getWidth() / 2, component.getHeight() / 2, 0, 0);
    }

    private static void drag(Component component, int x, int y, int dx, int dy) {
        component.dispatchEvent(new MouseEvent(
                component, MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1
        ));
        if (dx != 0 || dy != 0) {
            component.dispatchEvent(new MouseEvent(
                    component, MouseEvent.MOUSE_DRAGGED, 0, InputEvent.BUTTON1_DOWN_MASK, x + dx, y + dy, 0, false
            ));
        }
        component.dispatchEvent(new MouseEvent(
                component, MouseEvent.MOUSE_RELEASED, 0, 0, x + dx, y + dy, 1, false, MouseEvent.BUTTON1
        ));
    }

    private static BufferedImage painted(JComponent component) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        component.paint(image.getGraphics());
        return image;
    }

    private URL picture(String name, Color color) throws Exception {
        return picture(name, 8, 8, color);
    }

    private URL picture(String name, int width, int height, Color color) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics graphics = image.getGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, width, height);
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
}
