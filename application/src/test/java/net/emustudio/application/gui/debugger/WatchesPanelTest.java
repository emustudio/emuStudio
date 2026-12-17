/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.ValueView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static net.emustudio.application.gui.debugger.DebuggerWorkspace.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class WatchesPanelTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void invalidWatchStaysInactiveUntilItsEditedTextCompiles() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            workspace.machine.values.put("A", 65L);
            onEdt(() -> {
                Container watches = workspace.panel.watchesPanel();
                JTable values = values(watches);

                addWatch(watches, "A ==");

                assertEquals(List.of("A =="), workspace.session.config.getWatches());
                assertTrue(rowTooltip(values, 0).contains("Inactive"));
                assertTrue(workspace.session.watchErrors().containsKey("A =="));

                values.setRowSelectionInterval(0, 0);
                assertTrue(values.editCellAt(0, 0));
                JTextField editor = (JTextField) values.getEditorComponent();
                assertEquals("A ==", editor.getText());
                editor.setText("A");
                editor.postActionEvent();
                flushUiEvents();

                assertEquals(List.of("A"), workspace.session.config.getWatches());
                assertTrue(workspace.session.watchErrors().isEmpty());
                assertTrue(rowTooltip(values, 0).contains("0x41"));
                assertEquals(0, values.getSelectedRow());
            });
        }
    }

    @Test
    public void expressionEditsOnDoubleClickAndEscapeDiscardsDraftAcrossRefresh() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4, watching("A"))) {
            onEdt(() -> inFrame(workspace.panel.watchesPanel(), 320, 260, frame -> {
                JTable values = values(frame);
                assertTrue(values.isCellEditable(0, 0));
                assertFalse(values.isCellEditable(0, 1));

                clickCell(values, 0, 1);
                assertFalse(values.isEditing());
                clickCell(values, 1, 2);
                assertFalse(values.isEditing());
                clickCell(values, 0, 2);
                assertTrue(values.isEditing());

                JTextField editor = (JTextField) values.getEditorComponent();
                assertEquals("A", editor.getSelectedText());
                editor.setText("mem[0x0001]");
                workspace.machine.values.put("A", 7L);
                button(frame, "Refresh").doClick(0);
                workspace.session.update(() -> {});
                flushUiEvents();

                assertTrue(values.isEditing());
                assertEquals("mem[0x0001]", editor.getText());

                cancelEditing(values);
                flushUiEvents();

                assertFalse(values.isEditing());
                assertEquals(List.of("A"), workspace.session.config.getWatches());
                assertEquals("A", values.getValueAt(0, 0));
                assertEquals("0x7  * changed", values.getValueAt(0, 1));
            }));
        }
    }

    @Test
    public void memoryWatchShowsValueWithoutHeaderAndRefreshRereadsMemory() throws Exception {
        byte[] memory = {0, 17, 0, 0};
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(memory, session -> {})) {
            onEdt(() -> {
                Container watches = workspace.panel.watchesPanel();
                JTable values = values(watches);

                addWatch(watches, "mem[0x0001]");

                assertNull(values.getTableHeader());
                assertEquals(List.of("mem[0x0001]"), workspace.session.config.getWatches());
                assertEquals("mem[0x0001] = 0x11", rowTooltip(values, 0));

                memory[1] = 42;
                button(watches, "Refresh").doClick(0);
                flushUiEvents();

                assertTrue(rowTooltip(values, 0).contains("mem[0x0001] = 0x2A"));
            });
        }
    }

    @Test
    public void watchHelpShowsTheReferenceSuppliedByTheCpu() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(1)) {
            String reference = "Test CPU\nUse A for the accumulator.";
            when(workspace.machine.debug.getExpressionsHelp()).thenReturn(reference);
            AtomicReference<String> displayed = new AtomicReference<>();

            onEdt(() -> withDialog("Watch expression help",
                    () -> button(workspace.panel.watchesPanel(), "Show watch help").doClick(0),
                    dialog -> displayed.set(component(dialog, JTextArea.class, "Watch expression reference").getText())));

            assertEquals(reference, displayed.get());
        }
    }

    @Test
    public void valueMenuFormatsOnlyTheClickedRowAndKeepsItsChoiceOnRefresh() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(new byte[] {65, 0}, watching("mem[0]", "mem[0]"))) {
            onEdt(() -> inFrame(workspace.panel.watchesPanel(), 320, 260, frame -> {
                JTable values = values(frame);
                Rectangle expression = values.getCellRect(1, 0, true);
                rightClick(values, expression.x + 4, expression.y + 4);
                assertEquals(0, MenuSelectionManager.defaultManager().getSelectedPath().length);

                List<String> formats = List.of("Decimal", "Hexadecimal", "Octal", "Binary", "ASCII");
                List<String> shown = List.of("65", "0x41", "0o101", "1000001", "A");
                for (int index = 0; index < formats.size(); index++) {
                    JPopupMenu menu = valueMenu(values, 1);
                    assertEquals(formats.size(), menu.getComponentCount());
                    JRadioButtonMenuItem format = (JRadioButtonMenuItem) menu.getComponent(index);
                    assertEquals(formats.get(index), format.getText());
                    assertTrue(format.isEnabled());

                    choose(menu, format.getText());

                    assertEquals(shown.get(index), values.getValueAt(1, 1));
                    assertEquals("0x41", values.getValueAt(0, 1));
                }

                values.setRowSelectionInterval(0, 0);
                button(frame, "Remove watch").doClick(0);
                button(frame, "Refresh").doClick(0);

                assertEquals(1, values.getRowCount());
                assertEquals("A", values.getValueAt(0, 1));
            }));
        }
    }

    @Test
    public void valueMenuOffersFormatsSuppliedByTheCpu() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(1)) {
            Debugging.Expression watch = mock(Debugging.Expression.class);
            when(watch.display()).thenReturn(
                    new ValueView("1", List.of(new ValueView.Format("CRT order", "1000 0000")), false));
            doReturn(watch).when(workspace.machine.debug).compile("line[0]");
            workspace.session.editWatches(expressions -> expressions.add("line[0]"));

            onEdt(() -> inFrame(workspace.panel.watchesPanel(), 320, 260, frame -> {
                button(frame, "Refresh").doClick(0);
                JTable values = values(frame);

                choose(valueMenu(values, 0), "CRT order");

                assertEquals("1000 0000", values.getValueAt(0, 1));
            }));
        }
    }

    @Test
    public void movingWatchesKeepsTheirFormatsAndSavesTheirOrder() throws Exception {
        Path file = temporary.getRoot().toPath().resolve("watch-order.toml");
        try (ComputerConfig computer = ComputerConfig.create("Watches", file);
             DebuggerWorkspace workspace = DebuggerWorkspace.open(new byte[] {65, 66}, computer.getConfig(),
                     watching("mem[0]", "mem[1]", "mem[0]"))) {
            WatchesPanel panel = (WatchesPanel) workspace.panel.watchesPanel();
            onEdt(() -> inFrame(panel, 320, 260, frame -> {
                JTable values = values(frame);
                assertTrue(values.getDragEnabled());
                assertEquals(DropMode.INSERT_ROWS, values.getDropMode());
                choose(valueMenu(values, 2), "Decimal");

                panel.moveWatch(2, 0);

                assertEquals(0, values.getSelectedRow());
                assertEquals("65", values.getValueAt(0, 1));
                assertEquals("0x41", values.getValueAt(1, 1));

                panel.moveWatch(0, 2);
                button(frame, "Refresh").doClick(0);

                assertEquals(1, values.getSelectedRow());
                assertEquals("0x41", values.getValueAt(0, 1));
                assertEquals("65", values.getValueAt(1, 1));
                assertEquals("mem[1]", values.getValueAt(2, 0));
            }));
        }
        try (ComputerConfig saved = ComputerConfig.load(file)) {
            assertEquals(List.of("mem[0]", "mem[0]", "mem[1]"), new DebuggerConfig(saved.getConfig()).getWatches());
        }
    }

    @Test
    public void rapidExecutionSnapshotsKeepThePublishedWatchRowsStable() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(2, watching("A"))) {
            AtomicInteger changes = new AtomicInteger();
            onEdt(() -> {
                values(workspace.panel.watchesPanel()).getModel().addTableModelListener(event -> changes.incrementAndGet());
                // Steps join on the EDT so that every snapshot is published before the UI can apply one.
                for (int i = 0; i < 100; i++) workspace.machine.execution.step().join();
            });
            onEdt(() -> {});

            onEdt(() -> {
                JTable values = values(workspace.panel.watchesPanel());
                assertEquals(1, values.getRowCount());
                assertEquals("A = 0x0", rowTooltip(values, 0));
                assertEquals(0, changes.get());
            });
        }
    }

    private static DebuggerWorkspace.Setup watching(String... expressions) {
        return session -> {
            session.editWatches(watches -> watches.addAll(List.of(expressions)));
            session.update(() -> {});
        };
    }

    private static JTable values(Container watches) {
        return component(watches, JTable.class, "Watch expressions and values");
    }

    private static void addWatch(Container watches, String expression) {
        withDialog("Add watch", () -> button(watches, "Add watch").doClick(0), dialog -> {
            component(dialog, JTextField.class, "Expression").setText(expression);
            JButton add = dialog.getRootPane().getDefaultButton();
            assertEquals("Add", add.getText());
            add.doClick(0);
        });
        flushUiEvents();
    }

    private static void clickCell(JTable table, int column, int clicks) {
        Rectangle cell = table.getCellRect(0, column, true);
        click(table, cell.x + 4, cell.y + 4, clicks);
    }

    private static JPopupMenu valueMenu(JTable values, int row) {
        Rectangle cell = values.getCellRect(row, 1, true);
        rightClick(values, cell.x + 4, cell.y + 4);
        return (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0];
    }

    private static void choose(JPopupMenu menu, String format) {
        button(menu, format).doClick(0);
        menu.setVisible(false);
    }

    private static void cancelEditing(JTable table) {
        Object cancel = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
        table.getActionMap().get(cancel).actionPerformed(new ActionEvent(table, 0, "cancel"));
    }
}
