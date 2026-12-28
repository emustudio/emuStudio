/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.ui.swing;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.SplitWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.TextField;
import org.junit.After;
import org.junit.Test;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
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
                assertEquals(3, OnSwing.findOne(panel, JTabbedPane.class).getTabCount());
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

    private static JLabel label(Container root, String text) {
        for (JLabel label : OnSwing.find(root, JLabel.class)) {
            if (text.equals(label.getText())) {
                return label;
            }
        }
        return null;
    }
}
