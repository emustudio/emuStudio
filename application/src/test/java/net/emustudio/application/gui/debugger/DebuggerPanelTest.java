/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.DebuggerTestMachine;
import net.emustudio.application.emulation.debugger.InstructionRecording;
import net.emustudio.application.emulation.debugger.UserAnnotations;
import net.emustudio.application.gui.LogCapture;
import net.emustudio.application.gui.dialogs.BreakpointDialog;
import net.emustudio.application.gui.dialogs.RecordingDialog;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.debugger.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static net.emustudio.application.emulation.debugger.DebuggerTestMachine.activeRecording;
import static net.emustudio.application.emulation.debugger.DebuggerTestMachine.recordedEvents;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

public class DebuggerPanelTest {
    private static final java.awt.Color CURRENT_POSITION_BACKGROUND = new java.awt.Color(0xffb3b3);

    @Rule
    public final ExternalResource currentPositionColor = new ExternalResource() {
        private final String key = "emuStudio.currentPositionBackground";
        private Object previous;

        @Override
        protected void before() {
            previous = UIManager.get(key);
            UIManager.put(key, CURRENT_POSITION_BACKGROUND);
        }

        @Override
        protected void after() {
            UIManager.put(key, previous);
        }
    };
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    private static void clickFlowEndpoint(DebugTableImpl table, int address) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (table.instructionModel().getLocationAt(row) != address) continue;
            int column = table.convertColumnIndexToView(table.instructionModel().flowColumnIndex());
            java.awt.Rectangle cell = table.getCellRect(row, column, true);
            for (int type : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED,
                    java.awt.event.MouseEvent.MOUSE_RELEASED, java.awt.event.MouseEvent.MOUSE_CLICKED}) {
                table.dispatchEvent(new java.awt.event.MouseEvent(table, type, System.currentTimeMillis(), 0,
                        cell.x + 11, (int) cell.getCenterY(), 1, false, java.awt.event.MouseEvent.BUTTON1));
            }
            return;
        }
        throw new AssertionError("Missing flow endpoint " + address);
    }

    private static void rightClick(JTable table, Rectangle cell) {
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_RELEASED, 0, 0,
                cell.x + 4, cell.y + 4, 1, true, MouseEvent.BUTTON3));
    }

    private static void addWatch(Container watches, String source) {
        AtomicBoolean opened = new AtomicBoolean();
        SwingUtilities.invokeLater(() -> {
            for (Window window : Window.getWindows()) {
                if (window instanceof JDialog && window.isShowing() && ((JDialog) window).getTitle().equals("Add watch")) {
                    JDialog dialog = (JDialog) window;
                    try {
                        component(dialog, JTextField.class, "Expression").setText(source);
                        JButton add = dialog.getRootPane().getDefaultButton();
                        opened.set(add.getText().equals("Add"));
                        add.doClick(0);
                    } finally {
                        dialog.dispose();
                    }
                    return;
                }
            }
        });
        button(watches, "Add watch").doClick(0);
        assertTrue(opened.get());
    }

    private static RecordingDialog activeRecordingDialog() {
        for (Window window : Window.getWindows())
            if (window instanceof RecordingDialog && window.isShowing()) return (RecordingDialog) window;
        throw new AssertionError("Recording dialog missing");
    }

    private static void awaitRecordingPage(Workspace workspace, int address, int rows, Runnable action) throws Exception {
        CountDownLatch displayed = new CountDownLatch(1);
        String firstAddress = String.format("%04X", address);
        SwingUtilities.invokeAndWait(() -> {
            JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
            timeline.getModel().addTableModelListener(new TableModelListener() {
                @Override
                public void tableChanged(TableModelEvent event) {
                    if (timeline.getRowCount() == rows && firstAddress.equals(timeline.getValueAt(0, 0))) {
                        timeline.getModel().removeTableModelListener(this);
                        displayed.countDown();
                    }
                }
            });
            action.run();
        });
        assertTrue("Recording page beginning at " + firstAddress, displayed.await(5, TimeUnit.SECONDS));
    }

    private static InstructionRecording.Event traceEvent(long sequence, String mnemonic, String opcode, boolean completed) {
        return event(sequence, 0, mnemonic, opcode, List.of(), completed);
    }

    private static InstructionRecording.Event event(long sequence, int address, String summary, String foldKey,
                                                    List<ViewRow> rows, boolean completed) {
        return new InstructionRecording.Event(sequence, completed,
                new StepView(summary, summary + "/" + foldKey, OptionalInt.of(address), rows));
    }

    private static ViewRow changed(String name, int before, int after) {
        return new ViewRow("Machine state", name, Integer.toHexString(before).toUpperCase(),
                Integer.toHexString(after).toUpperCase(), before != after, List.of(), List.of());
    }

    private static ViewRow access(boolean write, String before, String after) {
        return new ViewRow("Memory accesses", (write ? "WRITE" : "READ") + " 0003", before, after, write,
                write ? List.of("test/write/3") : List.of(),
                List.of(new NavLink("Find earlier write", "test/write/3")));
    }

    private static void capture(DebuggerSession session, InstructionRecording.Event event) {
        session.afterStep(new Debugging.Step(
                event.completed, Optional.empty(), OptionalInt.empty(), Optional.of(event.view)));
    }

    private static void showRecording(Workspace workspace, List<InstructionRecording.Event> events) {
        workspace.session.startRecording(new InstructionRecording.Options(
                InstructionRecording.Mode.LAST, InstructionRecording.DEFAULT_LIMIT, null));
        long previous = events.isEmpty() ? 0 : events.get(0).sequence - 1;
        for (InstructionRecording.Event event : events) {
            // Steps without a view still consume sequence numbers, which keeps the given gaps.
            for (long gap = previous + 1; gap < event.sequence; gap++)
                workspace.session.afterStep(new Debugging.Step(
                        true, Optional.empty(), OptionalInt.empty(), Optional.empty()));
            capture(workspace.session, event);
            previous = event.sequence;
        }
        workspace.session.stopRecording();
        selectRecording(workspace);
        component(workspace.panel, RecordingPanel.class, null).refresh();
    }

    private static void selectRecording(Workspace workspace) {
        JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
        tabs.setSelectedIndex(tabs.indexOfTab("Recording"));
    }

    private static JButton recordingControl(Workspace workspace) {
        return component(workspace.panel, JButton.class, "recordInstructions");
    }

    private static RecordingPanel recordingPanel(Workspace workspace) {
        JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
        return (RecordingPanel) tabs.getComponentAt(tabs.indexOfTab("Recording"));
    }

    private static void flushUiEvents() {
        java.awt.SecondaryLoop loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        SwingUtilities.invokeLater(loop::exit);
        Timer timeout = new Timer(5000, event -> loop.exit());
        timeout.setRepeats(false);
        timeout.start();
        try {
            loop.enter();
        } finally {
            timeout.stop();
        }
    }

    private static void pressKey(JComponent component, String key) {
        Object binding = component.getInputMap().get(KeyStroke.getKeyStroke(key));
        assertNotNull("Missing key binding: " + key, binding);
        Action action = component.getActionMap().get(binding);
        assertNotNull("Missing key action: " + key, action);
        action.actionPerformed(new java.awt.event.ActionEvent(component, java.awt.event.ActionEvent.ACTION_PERFORMED, key));
    }

    private static void chooseAnnotationFile(Container panel, String action, Path file) {
        AtomicReference<String> dialogTitle = new AtomicReference<>();
        Timer timer = new Timer(100, event -> {
            for (Window window : Window.getWindows()) {
                if (!(window instanceof JDialog) || !window.isShowing()) continue;
                JFileChooser chooser = findComponent((Container) window, JFileChooser.class, null);
                if (chooser == null) continue;
                ((Timer) event.getSource()).stop();
                chooser.setSelectedFile(file.toFile());
                dialogTitle.set(((JDialog) window).getTitle());
                chooser.approveSelection();
            }
        });
        timer.start();
        try {
            button(panel, action).doClick(0);
        } finally {
            timer.stop();
        }
        assertEquals("File chooser title", action, dialogTitle.get());
    }

    private static JTextField annotationField(Container dialog, String name) {
        return (JTextField) component(dialog, JLabel.class, name).getLabelFor();
    }

    private static void editAnnotationDialog(Container panel, String title, String buttonName, Consumer<Container> edit) {
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        AtomicBoolean opened = new AtomicBoolean();
        Timer timer = new Timer(100, event -> {
            for (java.awt.Window window : java.awt.Window.getWindows()) {
                if (!(window instanceof JDialog) || !window.isShowing() || !title.equals(((JDialog) window).getTitle()))
                    continue;
                ((Timer) event.getSource()).stop();
                opened.set(true);
                try {
                    edit.accept((Container) window);
                    button((Container) window, "Save annotation").doClick(0);
                    if (window.isShowing()) throw new AssertionError("Annotation dialog did not close after save");
                } catch (Throwable error) {
                    failure.set(error);
                } finally {
                    window.dispose();
                }
            }
        });
        timer.start();
        try {
            button(panel, buttonName).doClick(0);
        } finally {
            timer.stop();
        }
        if (failure.get() != null) throw new AssertionError(failure.get());
        assertTrue("Expected annotation dialog", opened.get());
    }

    private static DecodedInstruction instruction(int address) {
        return DecodedInstruction.of(address, 1, "NOP", "00");
    }

    private static void observed(DebuggerSession session, int address, OptionalInt next) {
        observed(session, instruction(address), next);
    }

    private static void observed(DebuggerSession session, DecodedInstruction instruction, OptionalInt next) {
        session.afterStep(new Debugging.Step(true, Optional.of(instruction), next, Optional.empty()));
    }

    private static AbstractButton button(Container root, String name) {
        return component(root, AbstractButton.class, name);
    }

    private static <T> String renderedRowTooltip(JList<T> list, int row) {
        return ((JComponent) list.getCellRenderer().getListCellRendererComponent(
                list, list.getModel().getElementAt(row), row, false, false)).getToolTipText();
    }

    private static String renderedRowTooltip(JTable table, int row) {
        return ((JComponent) table.prepareRenderer(table.getCellRenderer(row, 0), row, 0)).getToolTipText();
    }

    private static <T extends Component> T component(Container root, Class<T> type, String name) {
        T found = findComponent(root, type, name);
        if (found == null) throw new AssertionError("Missing " + type.getSimpleName() + ": " + name);
        return found;
    }

    private static <T extends Component> T findComponent(Container root, Class<T> type, String name) {
        for (Component child : root.getComponents()) {
            String accessible = child instanceof JComponent
                    ? ((JComponent) child).getAccessibleContext().getAccessibleName() : null;
            String tooltip = child instanceof JComponent ? ((JComponent) child).getToolTipText() : null;
            if (type.isInstance(child) && (name == null || name.equals(child.getName()) || name.equals(accessible)
                    || name.equals(tooltip))) return type.cast(child);
            if (child instanceof Container) {
                T nested = findComponent((Container) child, type, name);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    @Test
    public void instructionTracingHasNoSeparateRunControl() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[16]}, 16, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                assertNull(findComponent(workspace.panel, AbstractButton.class, "Trace instructions during Run"));
            });
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            SwingUtilities.invokeAndWait(() -> {
                assertNull(findComponent(workspace.panel, AbstractButton.class, "Trace instructions during Run"));
            });
            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
        }
    }

    @Test
    public void runningHidesFoldedRowsBeforeTheQueuedUiUpdate() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[16]}, 16, session -> {
            for (int at = 0; at < 12; at++) observed(session, at, OptionalInt.of(at + 1));
        })) {
            SwingUtilities.invokeAndWait(() -> {
                DebugTableModel model = workspace.table.instructionModel();
                workspace.panel.navigate(0);
                model.setFoldRepeats(true);
                int foldedRow = model.rowForAddress(1);
                assertTrue(model.isFolded(foldedRow));

                workspace.machine.state(CPU.RunState.STATE_RUNNING);
                assertNull(model.getValueAt(foldedRow, 2));
                assertFalse(model.isFolded(foldedRow));
            });

            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            SwingUtilities.invokeAndWait(() -> {
                DebugTableModel model = workspace.table.instructionModel();
                assertTrue(model.isFolded(model.rowForAddress(1)));
            });
        }
    }

    @Test
    public void foldedListingSelectionKeepsSummaryAndDisablesAmbiguousPopupActions() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[16]}, 16, session -> {
            for (int at = 0; at < 12; at++) observed(session, at, OptionalInt.of(at + 1));
        })) {
            SwingUtilities.invokeAndWait(() -> {
                DebugTableModel model = workspace.table.instructionModel();
                model.setMaxRows(7);
                workspace.panel.navigate(0);
                model.setFoldRepeats(true);
                workspace.table.getSelectionModel().addListSelectionListener(event -> {
                    if (!event.getValueIsAdjusting() && workspace.table.getSelectedRow() >= 0)
                        workspace.panel.followAddress(model.getLocationAt(workspace.table.getSelectedRow()));
                });
                int row = model.rowForAddress(6);
                workspace.table.setRowSelectionInterval(row, row);
                assertTrue(model.isFolded(workspace.table.getSelectedRow()));
                assertEquals("NOP × 11", model.getValueAt(row, 2));
                JPopupMenu popup = workspace.table.getComponentPopupMenu();
                for (javax.swing.event.PopupMenuListener listener : popup.getPopupMenuListeners())
                    listener.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup));
                assertFalse(popup.getComponent(0).isEnabled());
                assertFalse(popup.getComponent(2).isEnabled());
                assertFalse(workspace.session.isBreakpointSet(1));

                workspace.panel.navigate(6);
                assertEquals(6, model.getLocationAt(workspace.table.getSelectedRow()));
                assertFalse(model.isFolded(workspace.table.getSelectedRow()));
                workspace.table.clearSelection();
                model.refreshFolding();
                assertEquals(-1, workspace.table.getSelectedRow());

            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void flowArrowClicksFollowOutgoingAndIncomingAddressesWithoutMovingPc() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[8]}, 8, session -> {
            observed(session, 0, OptionalInt.of(1));
            observed(session, 1, OptionalInt.of(3));
        })) {
            SwingUtilities.invokeAndWait(() -> {
                DebugTableImpl table = workspace.table;
                table.setSize(table.getPreferredSize().width, 78);
                table.doLayout();
                workspace.panel.navigate(0);
                clickFlowEndpoint(table, 1);
                assertEquals(1, table.instructionModel().getLocationAt(table.getSelectedRow()));
                clickFlowEndpoint(table, 0);
                assertEquals(0, table.instructionModel().getLocationAt(table.getSelectedRow()));
                assertTrue(workspace.panel.isInstructionView());

                assertNull(workspace.sourcePosition.get());
            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void annotationsAndBreakpointNavigationUseCpuAddressesRegardlessOfMemoryCellType() throws Exception {
        for (Class<?> cellType : List.of(Integer.class, Byte.class)) {
            try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
                doReturn(cellType).when(session.memory).getCellTypeClass();
                when(session.memory.getSize()).thenReturn(0);
                session.annotations().add(new UserAnnotations.Entry(1, "entry", "CODE"));
                when(net.emustudio.application.TestCpu.context(session.cpu).getInstructionLocation()).thenReturn(1);
                session.setBreakpoint(1, true);
                clearInvocations(session.memory);
            })) {
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(button(workspace.panel, "Annotate inspected address").isEnabled());
                    JTextField search = component(workspace.panel, JTextField.class, "Search annotations");
                    JList<?> list = component(search.getComponentPopupMenu(), JList.class, "Annotations");
                    assertEquals(1, list.getModel().getSize());
                    assertEquals("entry", ((MemoryAnnotations.Entry) list.getModel().getElementAt(0)).text);
                });
                workspace.machine.state(CPU.RunState.STATE_RUNNING);
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(workspace.session.beforeStep());
                    workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
                });
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(workspace.panel.isInstructionView());
                    assertEquals(1, workspace.table.instructionModel().getLocationAt(workspace.table.getSelectedRow()));
                });
                verify(workspace.machine.memory, never()).getCellTypeClass();
                verify(workspace.machine.memory, never()).getSize();
            }
        }
    }

    @Test
    public void stepDoesNotRenderCellsForSizingOrResetUserColumnWidths() throws Exception {
        AtomicInteger pc = new AtomicInteger();
        try (Workspace workspace = workspace(new byte[][]{new byte[8]}, 8, session -> {
            when(net.emustudio.application.TestCpu.context(session.cpu).getInstructionLocation())
                    .thenAnswer(call -> pc.get());
            when(session.cpu.step()).thenAnswer(call -> {
                pc.incrementAndGet();
                return CPU.RunState.STATE_STOPPED_BREAK;
            });
        })) {
            AtomicInteger rendered = new AtomicInteger();
            AtomicInteger updates = new AtomicInteger();
            SwingUtilities.invokeAndWait(() -> {
                flushUiEvents();
                workspace.table.instructionModel().addTableModelListener(event -> updates.incrementAndGet());
                workspace.table.setDefaultRenderer(String.class, new javax.swing.table.DefaultTableCellRenderer() {
                    @Override
                    public Component getTableCellRendererComponent(JTable table, Object value,
                                                                   boolean selected, boolean focus, int row, int column) {
                        rendered.incrementAndGet();
                        return super.getTableCellRendererComponent(table, value, selected, focus, row, column);
                    }
                });
                workspace.table.getColumnModel().getColumn(2).setPreferredWidth(350);
            });

            workspace.machine.execution.step().join();

            SwingUtilities.invokeAndWait(() -> {
                flushUiEvents();
                assertEquals("Steps must not measure table cells", 0, rendered.get());
                assertEquals("One table update per completed step", 1, updates.get());
                assertEquals(350, workspace.table.getColumnModel().getColumn(2).getPreferredWidth());
                assertTrue(workspace.table.instructionModel().isRowAtCurrentInstruction(1));
                assertEquals(-1, workspace.table.getSelectedRow());
            });
        }
    }

    @Test
    public void annotationSearchUsesEngineEntriesAndPreservesSelectionAfterReplacement() throws Exception {
        MemoryAnnotations.Entry initial = new MemoryAnnotations.Entry(UserAnnotations.OWNER, 100, 1, 4,
                "CODE", "original", null);
        MemoryAnnotations.Entry replacement = new MemoryAnnotations.Entry(UserAnnotations.OWNER, 100, 1, 4,
                "CODE", "updated", null);
        try (Workspace workspace = workspace(new byte[][]{new byte[8]}, 8, session -> {
            session.annotationEngine.replaceOwner(UserAnnotations.OWNER, List.of(initial));
            session.annotationEngine.replaceOwner(42, List.of(new MemoryAnnotations.Entry(42, 1, 1, 4,
                    "label", "compiler label", null)));
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JTextField search = component(workspace.panel, JTextField.class, "Search annotations");
                JList<?> list = component(search.getComponentPopupMenu(), JList.class, "Annotations");
                assertEquals(1, list.getModel().getSize());
                assertSame(initial, list.getModel().getElementAt(0));
                list.setSelectedIndex(0);
                workspace.session.annotationEngine.replaceOwner(UserAnnotations.OWNER, List.of(replacement));
                workspace.panel.stepCompleted();
                flushUiEvents();
                assertSame(replacement, list.getSelectedValue());
                search.setText("compiler");
                assertEquals(0, list.getModel().getSize());
                search.setText("updated");
                assertEquals(1, list.getModel().getSize());
                assertSame(replacement, list.getModel().getElementAt(0));
            });
        }
    }

    @Test
    public void refreshingUnchangedAnnotationsDoesNotRebuildListOrClearSelection() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[8]}, 8, session ->
                session.annotations().add(new UserAnnotations.Entry(0, "start", "CODE")))) {
            AtomicInteger changes = new AtomicInteger();
            SwingUtilities.invokeAndWait(() -> {
                JTextField search = component(workspace.panel, JTextField.class, "Search annotations");
                JList<?> list = component(search.getComponentPopupMenu(), JList.class, "Annotations");
                list.setSelectedIndex(0);
                list.getModel().addListDataListener(new javax.swing.event.ListDataListener() {
                    public void intervalAdded(javax.swing.event.ListDataEvent event) {
                        changes.incrementAndGet();
                    }

                    public void intervalRemoved(javax.swing.event.ListDataEvent event) {
                        changes.incrementAndGet();
                    }

                    public void contentsChanged(javax.swing.event.ListDataEvent event) {
                        changes.incrementAndGet();
                    }
                });
                workspace.panel.stepCompleted();
                flushUiEvents();
                assertEquals(0, changes.get());
                assertEquals(0, list.getSelectedIndex());
                workspace.session.annotations().add(new UserAnnotations.Entry(1, "next", "CODE"));
                flushUiEvents();
                assertEquals(2, list.getModel().getSize());
                assertTrue(changes.get() > 0);
            });
        }
    }

    @Test
    public void annotationEventsUpdateSearchOnSwingAndIgnoreQueuedChangesAfterClose() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[8]}, 8, session ->
                session.annotations().add(new UserAnnotations.Entry(0, "start", "CODE")))) {
            AtomicInteger changes = new AtomicInteger();
            java.util.concurrent.atomic.AtomicReference<JList<?>> rows = new java.util.concurrent.atomic.AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                JTextField search = component(workspace.panel, JTextField.class, "Search annotations");
                JList<?> list = component(search.getComponentPopupMenu(), JList.class, "Annotations");
                rows.set(list);
                list.setSelectedIndex(0);
                list.getModel().addListDataListener(new javax.swing.event.ListDataListener() {
                    private void changed() {
                        assertTrue(SwingUtilities.isEventDispatchThread());
                        changes.incrementAndGet();
                    }

                    public void intervalAdded(javax.swing.event.ListDataEvent event) {
                        changed();
                    }

                    public void intervalRemoved(javax.swing.event.ListDataEvent event) {
                        changed();
                    }

                    public void contentsChanged(javax.swing.event.ListDataEvent event) {
                        changed();
                    }
                });
            });
            // Model updates may arrive from a compiler or another worker, without a CPU step.
            workspace.session.annotations().add(new UserAnnotations.Entry(1, "next", "CODE"));
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(2, rows.get().getModel().getSize());
                assertEquals(0, rows.get().getSelectedIndex());
                JTextField search = component(workspace.panel, JTextField.class, "Search annotations");
                search.setText("next");
                assertEquals(1, rows.get().getModel().getSize());
                assertEquals("next", ((MemoryAnnotations.Entry) rows.get().getModel().getElementAt(0)).text);
                workspace.session.annotations().add(new UserAnnotations.Entry(2, "next again", "CODE"));
                workspace.panel.close();
                changes.set(0);
                flushUiEvents();
                assertEquals(0, changes.get());
                assertEquals(1, rows.get().getModel().getSize());
            });
        }
    }

    @Test
    public void defaultInstructionSelectionStaysEmptyThroughTabsRefreshAndStepping() throws Exception {
        AtomicInteger pc = new AtomicInteger();
        try (Workspace workspace = workspace(new byte[][]{new byte[8]}, 8, session ->
                when(net.emustudio.application.TestCpu.context(session.cpu).getInstructionLocation())
                        .thenAnswer(call -> pc.get()))) {
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(-1, workspace.table.getSelectedRow());
                assertTrue(workspace.table.instructionModel().isRowAtCurrentInstruction(1));
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                workspace.panel.showInstructions();
                assertEquals(-1, workspace.table.getSelectedRow());
                workspace.table.instructionModel().setMaxRows(5);
                assertEquals(-1, workspace.table.getSelectedRow());
                pc.set(2);
                workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(-1, workspace.table.getSelectedRow());
                assertTrue(workspace.table.instructionModel().isRowAtCurrentInstruction(2));
                workspace.panel.navigate(3);
                assertEquals(3, workspace.table.instructionModel().getLocationAt(workspace.table.getSelectedRow()));
                workspace.table.clearSelection();
                workspace.table.instructionModel().memoryChanged(0, 0);
                assertEquals(-1, workspace.table.getSelectedRow());
                pc.set(4);
                workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(-1, workspace.table.getSelectedRow());
                assertTrue(workspace.table.instructionModel().isRowAtCurrentInstruction(2));
            });
        }
    }

    @Test
    public void recordingFailureIsLoggedWhileRunningAndFreshCaptureCanStart() throws Exception {
        try (LogCapture logs = new LogCapture(InstructionRecording.class);
             Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session ->
                     session.startRecording(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 10, null)))) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            workspace.session.failed("Instruction recording failed: disk full");
            assertTrue(logs.contains("Instruction recording failed: disk full"));
            assertFalse(workspace.session.recording.isRecording());
            SwingUtilities.invokeAndWait(() -> {
                button(workspace.panel.watchesPanel(), "Refresh").doClick(0);
                flushUiEvents();
                assertNull(findComponent(workspace.panel, JLabel.class, "Debugger diagnostic"));
                assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());
                recordingControl(workspace).doClick(0);
                flushUiEvents();

                assertTrue(workspace.session.recording.isRecording());
                assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());
            });
        }
    }

    @Test
    public void watchEditsKeepInvalidTextInactiveUntilCorrected() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            workspace.machine.values.put("A", 65L);
            SwingUtilities.invokeAndWait(() -> {
                Container watches = workspace.panel.watchesPanel();
                assertNull(findComponent(watches, JTextField.class, "Expression"));
                addWatch(watches, "A ==");
                flushUiEvents();

                assertEquals(List.of("A =="), workspace.session.config.getWatches());
                JTable values = component(watches, JTable.class, "Watch expressions and values");
                assertTrue(renderedRowTooltip(values, 0).contains("Inactive"));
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
                values.setRowSelectionInterval(0, 0);
                assertTrue(renderedRowTooltip(values, 0).contains("0x41"));
                assertEquals(0, values.getSelectedRow());
                assertNull(findComponent(watches, AbstractButton.class, "Edit register"));
            });
        }
    }

    @Test
    public void watchCellsEditOnDoubleClickAndEscapeDiscardsDraftAcrossRefresh() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
            session.editWatches(expressions -> expressions.add("A"));
            session.update(() -> {
            });
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JFrame frame = new JFrame();
                try {
                    frame.setContentPane(workspace.panel.watchesPanel());
                    frame.setSize(320, 260);
                    frame.setVisible(true);
                    JTable values = component(frame, JTable.class, "Watch expressions and values");
                    assertTrue(values.isCellEditable(0, 0));
                    assertFalse(values.isCellEditable(0, 1));
                    java.awt.Rectangle cell = values.getCellRect(0, 0, true);
                    values.dispatchEvent(new java.awt.event.MouseEvent(values, java.awt.event.MouseEvent.MOUSE_CLICKED,
                            0, 0, cell.x + 4, cell.y + 4, 1, false, java.awt.event.MouseEvent.BUTTON1));
                    assertFalse(values.isEditing());
                    java.awt.Rectangle valueCell = values.getCellRect(0, 1, true);
                    values.dispatchEvent(new java.awt.event.MouseEvent(values, java.awt.event.MouseEvent.MOUSE_CLICKED,
                            0, 0, valueCell.x + 4, valueCell.y + 4, 2, false, java.awt.event.MouseEvent.BUTTON1));
                    assertFalse(values.isEditing());
                    values.dispatchEvent(new java.awt.event.MouseEvent(values, java.awt.event.MouseEvent.MOUSE_CLICKED,
                            0, 0, cell.x + 4, cell.y + 4, 2, false, java.awt.event.MouseEvent.BUTTON1));
                    assertTrue(values.isEditing());
                    JTextField editor = (JTextField) values.getEditorComponent();
                    assertEquals("A", editor.getSelectedText());
                    editor.setText("mem[0x0001]");
                    workspace.machine.values.put("A", 7L);
                    button(frame, "Refresh").doClick(0);
                    workspace.session.update(() -> {
                    });
                    flushUiEvents();
                    assertTrue(values.isEditing());
                    assertEquals("mem[0x0001]", editor.getText());
                    Object cancel = values.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                            .get(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0));
                    values.getActionMap().get(cancel).actionPerformed(new java.awt.event.ActionEvent(values, 0, "cancel"));
                    flushUiEvents();
                    assertFalse(values.isEditing());
                    assertEquals(List.of("A"), workspace.session.config.getWatches());
                    assertEquals("A", values.getValueAt(0, 0));
                    assertTrue(values.getValueAt(0, 1).toString(), values.getValueAt(0, 1).toString().startsWith("0x7"));
                } finally {
                    frame.dispose();
                }
            });
        }
    }

    @Test
    public void watchesShowValuesWithoutTabsAndEvaluateMemoryExpressions() throws Exception {
        byte[] memory = {0, 17, 0, 0};
        try (Workspace workspace = workspace(new byte[][]{memory}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                Container watches = workspace.panel.watchesPanel();
                assertNull(findComponent(watches, JTabbedPane.class, null));
                assertNull(findComponent(watches, JList.class, "Memory access watches"));
                addWatch(watches, "mem[0x0001]");
                flushUiEvents();
                JTable values = component(watches, JTable.class, "Watch expressions and values");
                assertNull(values.getTableHeader());
                assertEquals(List.of("mem[0x0001]"), workspace.session.config.getWatches());
                assertEquals("mem[0x0001] = 0x11", renderedRowTooltip(values, 0));
                memory[1] = 42;
                button(watches, "Refresh").doClick(0);
                flushUiEvents();
                assertTrue(renderedRowTooltip(values, 0).contains("mem[0x0001] = 0x2A"));
            });
        }
    }

    @Test
    public void watchHelpShowsTheReferenceSuppliedByTheCpu() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0}}, 1, session -> {
        })) {
            String reference = "Test CPU\nUse A for the accumulator.";
            when(workspace.machine.debug.getExpressionsHelp()).thenReturn(reference);
            SwingUtilities.invokeAndWait(() -> {
                AtomicReference<String> displayed = new AtomicReference<>();
                SwingUtilities.invokeLater(() -> {
                    for (Window window : Window.getWindows()) {
                        if (window instanceof JDialog && window.isShowing()
                                && ((JDialog) window).getTitle().equals("Watch expression help")) {
                            try {
                                displayed.set(component(window, JTextArea.class, "Watch expression reference").getText());
                            } finally {
                                window.dispose();
                            }
                            return;
                        }
                    }
                });
                button(workspace.panel.watchesPanel(), "Show watch help").doClick(0);
                assertEquals(reference, displayed.get());
            });
        }
    }

    @Test
    public void watchValueMenuFormatsOnlyTheClickedRowAndKeepsItsChoiceOnRefresh() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{65, 0}}, 2, session -> {
            session.editWatches(expressions -> expressions.addAll(List.of("mem[0]", "mem[0]")));
            session.update(() -> {
            });
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JFrame frame = new JFrame();
                try {
                    frame.setContentPane(workspace.panel.watchesPanel());
                    frame.setSize(320, 260);
                    frame.setVisible(true);
                    JTable values = component(frame, JTable.class, "Watch expressions and values");
                    Rectangle expressionCell = values.getCellRect(1, 0, true);
                    rightClick(values, expressionCell);
                    assertEquals(0, MenuSelectionManager.defaultManager().getSelectedPath().length);
                    List<String> formats = List.of("Decimal", "Hexadecimal", "Octal", "Binary", "ASCII");
                    List<String> expected = List.of("65", "0x41", "0o101", "1000001", "A");
                    for (int index = 0; index < formats.size(); index++) {
                        rightClick(values, values.getCellRect(1, 1, true));
                        JPopupMenu menu = (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0];
                        assertEquals(formats.size(), menu.getComponentCount());
                        JRadioButtonMenuItem format = (JRadioButtonMenuItem) menu.getComponent(index);
                        assertEquals(formats.get(index), format.getText());
                        assertTrue(format.isEnabled());
                        format.doClick(0);
                        menu.setVisible(false);
                        assertEquals(expected.get(index), values.getValueAt(1, 1));
                        assertEquals("0x41", values.getValueAt(0, 1));
                    }
                    values.setRowSelectionInterval(0, 0);
                    button(frame, "Remove watch").doClick(0);
                    button(frame, "Refresh").doClick(0);
                    assertEquals(1, values.getRowCount());
                    assertEquals("A", values.getValueAt(0, 1));
                } finally {
                    frame.dispose();
                }
            });
        }
    }

    @Test
    public void watchValueMenuOffersFormatsSuppliedByTheCpu() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0}}, 1, session -> {
        })) {
            Debugging.Expression watch = mock(Debugging.Expression.class);
            ValueView value = new ValueView("1", List.of(new ValueView.Format("CRT order", "1000 0000")), false);
            when(watch.display()).thenReturn(value);
            doReturn(watch).when((Debugging) workspace.machine.cpu).compile("line[0]");
            workspace.session.editWatches(expressions -> expressions.add("line[0]"));
            SwingUtilities.invokeAndWait(() -> {
                JFrame frame = new JFrame();
                try {
                    frame.setContentPane(workspace.panel.watchesPanel());
                    frame.setSize(320, 260);
                    frame.setVisible(true);
                    button(frame, "Refresh").doClick(0);
                    JTable values = component(frame, JTable.class, "Watch expressions and values");
                    rightClick(values, values.getCellRect(0, 1, true));
                    JPopupMenu menu = (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0];
                    button(menu, "CRT order").doClick(0);
                    menu.setVisible(false);
                    assertEquals("1000 0000", values.getValueAt(0, 1));
                } finally {
                    frame.dispose();
                }
            });
        }
    }

    @Test
    public void movingWatchesKeepsTheirFormatsAndSavesTheirOrder() throws Exception {
        Path file = temporary.getRoot().toPath().resolve("watch-order.toml");
        try (ComputerConfig computer = ComputerConfig.create("Watches", file);
             Workspace workspace = workspace(new byte[][]{{65, 66}}, 2, computer.getConfig(), session -> {
                 session.editWatches(expressions -> expressions.addAll(List.of("mem[0]", "mem[1]", "mem[0]")));
                 session.update(() -> {
                 });
             })) {
            SwingUtilities.invokeAndWait(() -> {
                JFrame frame = new JFrame();
                try {
                    WatchesPanel panel = (WatchesPanel) workspace.panel.watchesPanel();
                    frame.setContentPane(panel);
                    frame.setSize(320, 260);
                    frame.setVisible(true);
                    JTable values = component(frame, JTable.class, "Watch expressions and values");
                    assertTrue(values.getDragEnabled());
                    assertEquals(DropMode.INSERT_ROWS, values.getDropMode());
                    rightClick(values, values.getCellRect(2, 1, true));
                    JPopupMenu menu = (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0];
                    button(menu, "Decimal").doClick(0);
                    menu.setVisible(false);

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
                } finally {
                    frame.dispose();
                }
            });
        }
        try (ComputerConfig saved = ComputerConfig.load(file)) {
            assertEquals(List.of("mem[0]", "mem[0]", "mem[1]"), new DebuggerConfig(saved.getConfig()).getWatches());
        }
    }

    @Test
    public void recordingTabOwnsCaptureAndAnalysisControls() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                assertEquals(List.of("Debugger", "Recording"),
                        java.util.stream.IntStream.range(0, tabs.getTabCount())
                                .mapToObj(tabs::getTitleAt).collect(java.util.stream.Collectors.toList()));
                int recordingIndex = tabs.indexOfTab("Recording");
                assertNull(tabs.getIconAt(recordingIndex));
                Container recording = (Container) tabs.getComponentAt(recordingIndex);
                assertTrue(SwingUtilities.isDescendingFrom(recordingControl(workspace), recording));
                assertNotNull(component(recording, JTable.class, "Recorded instructions"));
                assertNotNull(component(recording, JTextPane.class, "Recorded instruction state"));
                assertNull(findComponent(workspace.panel, AbstractButton.class, "Analyze recording"));

                selectRecording(workspace);
                assertEquals(recording, tabs.getSelectedComponent());
                assertEquals(0, component(recording, JTable.class, "Recorded instructions").getRowCount());
                assertFalse(button(recording, "Pause recording").isEnabled());
                assertFalse(button(recording, "Stop recording").isEnabled());
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                assertTrue(workspace.panel.isInstructionView());
            });
        }
    }

    @Test
    public void recordingsHaveStableNumbersAndDefaultNamesAcrossCaptureModes() throws Exception {
        List<InstructionRecording.Event> events = new ArrayList<>();
        for (int i = 0; i < 4; i++) events.add(event(i + 1, i, "NOP", "00", List.of(), true));
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                button(recordingPanel(workspace), "Fold identical repeats").doClick(0);
                JComboBox<?> recordings = component(workspace.panel, JComboBox.class, "Recording");
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                for (InstructionRecording.Mode mode : InstructionRecording.Mode.values()) {
                    workspace.session.startRecording(new InstructionRecording.Options(mode, 2, null));
                    events.forEach(event -> capture(workspace.session, event));
                    recordingPanel(workspace).refresh();
                    button(workspace.panel, "Stop recording").doClick(0);
                    flushUiEvents();
                    selectRecording(workspace);
                    assertEquals((mode.ordinal() + 1) + " | Unnamed", recordings.getSelectedItem().toString());
                    assertEquals(2, timeline.getRowCount());
                }
                assertEquals("Start recording (last 1000 instructions)", recordingControl(workspace).getToolTipText());
                assertTrue(recordingControl(workspace).isEnabled());
            });
        }
    }

    @Test
    public void startRecordingTooltipFollowsPreparedRecordingSelection() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[256]}, 256, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JButton start = recordingControl(workspace);
                String defaultTooltip = "Start recording (last 1000 instructions)";
                assertEquals(defaultTooltip, start.getToolTipText());

                InstructionRecording recording = workspace.session.recording;
                InstructionRecording.AddressRange addresses = new InstructionRecording.AddressRange(0x0A, 0xFF);
                recording.prepare(new InstructionRecording.Options(InstructionRecording.Mode.FIRST, 1000, null));
                recording.prepare(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 250, addresses));
                recording.prepare(temporary.getRoot().toPath().resolve("filtered.emutrace"), addresses);
                recording.prepare(temporary.getRoot().toPath().resolve("continuous.emutrace"), null);
                recordingPanel(workspace).refresh();

                JComboBox<?> recordings = component(workspace.panel, JComboBox.class, "Recording");
                assertEquals("Start recording (until stopped)", start.getToolTipText());
                recordings.setSelectedIndex(2);
                assertEquals("Start recording (between 0x000A and 0x00FF)", start.getToolTipText());
                recordings.setSelectedIndex(1);
                assertEquals("Start recording (last 250 instructions between 0x000A and 0x00FF)", start.getToolTipText());
                recordings.setSelectedIndex(0);
                assertEquals("Start recording (keep first 1000 instructions)", start.getToolTipText());
                start.doClick(0);
                assertEquals(defaultTooltip, start.getToolTipText());
            });
        }
    }

    @Test
    public void creatingARecordingKeepsTheOldCaptureUntilStart() throws Exception {
        try (LogCapture logs = new LogCapture(RecordingDialog.class);
             Workspace workspace = workspace(new byte[][]{new byte[4]}, 4,
                     session -> session.startRecording(new InstructionRecording.Options(InstructionRecording.Mode.FIRST, 10, null)))) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            SwingUtilities.invokeAndWait(() -> {
                capture(workspace.session, traceEvent(1, "OLD", "00", true));
                SwingUtilities.invokeLater(() -> {
                    RecordingDialog dialog = activeRecordingDialog();
                    component(dialog, JTextField.class, "Instructions").setText("0");
                    button(dialog, "Create recording").doClick(0);
                    assertTrue(workspace.session.recording.isRecording());
                    assertEquals(10, activeRecording(workspace.session).options().limit);
                    assertEquals(1, recordedEvents(workspace.session).size());
                    assertTrue(logs.contains("Recording limit must be 1..1000000"));
                    dialog.dispose();
                });
                button(workspace.panel, "New recording").doClick(0);
                JComboBox<?> recordings = component(workspace.panel, JComboBox.class, "Recording");
                assertEquals(1, recordings.getItemCount());
                assertTrue(workspace.session.recording.isRecording());

                SwingUtilities.invokeLater(() -> {
                    capture(workspace.session, traceEvent(2, "LAST OLD", "01", true));
                    RecordingDialog dialog = activeRecordingDialog();
                    component(dialog, JTextField.class, "Instructions").setText("5");
                    button(dialog, "Create recording").doClick(0);
                });
                button(workspace.panel, "New recording").doClick(0);

                assertEquals(2, recordings.getItemCount());
                assertEquals("2 | Unnamed", recordings.getSelectedItem().toString());
                assertEquals(10, activeRecording(workspace.session).options().limit);
                assertTrue(((InstructionRecording.Recording) recordings.getSelectedItem()).isPending());
                assertFalse(button(workspace.panel, "Save recording").isEnabled());
                recordingControl(workspace).doClick(0);
                assertEquals(5, activeRecording(workspace.session).options().limit);
                assertSame(recordings.getSelectedItem(), activeRecording(workspace.session));
                assertTrue(recordedEvents(workspace.session).isEmpty());
                assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());
                recordings.setSelectedIndex(0);
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                assertEquals(2, timeline.getRowCount());
                assertEquals("LAST OLD", timeline.getValueAt(1, 1));
            });
            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
        }
    }

    @Test
    public void pauseAndContinueKeepOneRecordingAndStopDisablesBothControls() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4,
                session -> session.startRecording(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 10, null)))) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            SwingUtilities.invokeAndWait(() -> {
                capture(workspace.session, traceEvent(1, "FIRST", "00", true));
                AbstractButton pause = button(workspace.panel, "Pause recording");
                Icon pauseIcon = pause.getIcon();
                pause.doClick(0);
                assertTrue(workspace.session.recording.isPaused());
                assertEquals("Continue recording", pause.getToolTipText());
                assertNotEquals(pauseIcon, pause.getIcon());
                capture(workspace.session, traceEvent(2, "SKIP", "01", true));
                pause.doClick(0);
                capture(workspace.session, traceEvent(3, "SECOND", "02", true));
                button(workspace.panel, "Stop recording").doClick(0);

                assertFalse(workspace.session.recording.isRecording());
                assertFalse(pause.isEnabled());
                assertFalse(button(workspace.panel, "Stop recording").isEnabled());
                assertEquals(1, component(workspace.panel, JComboBox.class, "Recording").getItemCount());
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                assertEquals(2, timeline.getRowCount());
                assertEquals("SECOND", timeline.getValueAt(1, 1));
                assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());
            });
            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
        }
    }

    @Test
    public void recordingRenameAndDeletePreserveOtherCapturesAndNeverReuseNumbers() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                showRecording(workspace, List.of(traceEvent(1, "FIRST", "00", true)));
                showRecording(workspace, List.of(traceEvent(2, "SECOND", "01", true)));
                JComboBox<?> recordings = component(workspace.panel, JComboBox.class, "Recording");
                SwingUtilities.invokeLater(() -> {
                    for (Window window : Window.getWindows()) {
                        if (window instanceof JDialog && window.isShowing()
                                && ((JDialog) window).getTitle().equals("Edit recording")) {
                            JOptionPane input = component((Container) window, JOptionPane.class, null);
                            input.setInputValue("Loop <A&B>");
                            input.setValue(JOptionPane.OK_OPTION);
                            return;
                        }
                    }
                    throw new AssertionError("Missing recording rename dialog");
                });
                button(workspace.panel, "Edit recording").doClick(0);
                assertEquals("2 | Loop <A&B>", recordings.getSelectedItem().toString());
                button(workspace.panel, "Delete recording").doClick(0);
                assertEquals(1, recordings.getItemCount());
                assertEquals("1 | Unnamed", recordings.getSelectedItem().toString());
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                assertEquals("FIRST", timeline.getValueAt(0, 1));
                button(workspace.panel, "Delete recording").doClick(0);
                assertEquals(0, timeline.getRowCount());
                assertFalse(button(workspace.panel, "Edit recording").isEnabled());
                assertFalse(button(workspace.panel, "Delete recording").isEnabled());
                showRecording(workspace, List.of(traceEvent(3, "THIRD", "02", true)));
                assertEquals("3 | Unnamed", recordings.getSelectedItem().toString());
            });
        }
    }

    @Test
    public void recordedStateUsesBoldMonospacedSectionsAndMemoryNavigationFindsTheEarlierWriter() throws Exception {
        ViewRow write = new ViewRow("Memory", "Write @0010", "", "1", true,
                List.of("memory/write/16"), List.of());
        ViewRow read = new ViewRow("Memory", "Read @0010", "", "1", false, List.of(),
                List.of(new NavLink("Find earlier write", "memory/write/16")));
        ViewRow unchanged = new ViewRow("State", "A", "0", "0", false, List.of(), List.of());
        ViewRow pc = new ViewRow("State", "PC", "1135", "1137", true, List.of(), List.of());
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                showRecording(workspace, List.of(
                        event(1, 0, "WRITE", "01", List.of(write), true),
                        event(2, 1, "READ", "02", List.of(pc, unchanged, read), true)));
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                timeline.setRowSelectionInterval(1, 1);
                JTextPane detail = component(workspace.panel, JTextPane.class, "Recorded instruction state");
                JComboBox<?> memory = component(workspace.panel, JComboBox.class, "Memory navigation");
                assertEquals("Read 0x0010", memory.getSelectedItem().toString());
                assertEquals(EmuStudioGui.FONT_MONOSPACED.getFamily(), detail.getFont().getFamily());
                assertEquals(13, timeline.getFont().getSize());
                assertFalse(detail.getText().contains("A\t0"));
                button(workspace.panel, "Show unchanged values").doClick(0);
                assertTrue(detail.getText().contains("A\t0"));
                detail.setSize(600, 400);
                try {
                    double valueX = detail.modelToView2D(detail.getText().indexOf("1135")).getX();
                    assertEquals(valueX, detail.modelToView2D(detail.getText().indexOf("A\t0") + 2).getX(), 0.01);
                    assertEquals(valueX, detail.modelToView2D(detail.getText().indexOf("Read @0010\t")
                            + "Read @0010\t".length()).getX(), 0.01);
                } catch (javax.swing.text.BadLocationException failure) {
                    throw new AssertionError(failure);
                }
                for (String section : List.of("State", "Memory")) {
                    int offset = detail.getText().indexOf("\n" + section + "\n") + 1;
                    assertTrue(offset > 0);
                    assertTrue(javax.swing.text.StyleConstants.isBold(
                            detail.getStyledDocument().getCharacterElement(offset).getAttributes()));
                }
                button(workspace.panel, "Find previous write").doClick(0);
                assertEquals(0, timeline.getSelectedRow());
                assertEquals(0, memory.getItemCount());
                assertFalse(button(workspace.panel, "Find previous write").isEnabled());
            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void toolbarStartsRecentHistoryAndEscapeCancelsNewRecording() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                Icon recordIcon = recordingControl(workspace).getIcon();
                recordingControl(workspace).doClick(0);
                flushUiEvents();

                assertTrue(workspace.session.recording.isRecording());
                assertEquals(InstructionRecording.Mode.LAST, activeRecording(workspace.session).options().mode);
                assertEquals(1_000, activeRecording(workspace.session).options().limit);
                assertTrue(recordingControl(workspace).isEnabled());
                assertEquals(recordIcon, recordingControl(workspace).getIcon());
                assertTrue(button(workspace.panel, "Stop recording").isEnabled());
                capture(workspace.session, traceEvent(1, "NOP", "00", true));
                button(workspace.panel, "Stop recording").doClick(0);
                flushUiEvents();
                SwingUtilities.invokeLater(() -> {
                    RecordingDialog dialog = activeRecordingDialog();
                    JRootPane root = dialog.getRootPane();
                    Object key = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                            .get(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0));
                    root.getActionMap().get(key).actionPerformed(
                            new java.awt.event.ActionEvent(root, 0, "escape"));
                });
                button(workspace.panel, "New recording").doClick(0);
                flushUiEvents();

                assertFalse(workspace.session.recording.isRecording());
                assertTrue(recordingControl(workspace).isEnabled());
                assertEquals(1, recordedEvents(workspace.session).size());
            });
        }
    }

    @Test
    public void dialogEnablesOnlyRelevantFieldsAndRejectsInvalidInput() throws Exception {
        try (LogCapture logs = new LogCapture(RecordingDialog.class);
             Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
             })) {
            SwingUtilities.invokeAndWait(() -> {
                RecordingDialog dialog = new RecordingDialog(null, new EmuStudioGui(),
                        workspace.session, () -> {
                });
                try {
                    assertEquals("New recording", dialog.getTitle());
                    JCheckBox range = component(dialog, JCheckBox.class, "Specific address range");
                    JComboBox<?> order = component(dialog, JComboBox.class, "Instruction order");
                    JTextField count = component(dialog, JTextField.class, "Instructions");
                    JTextField from = component(dialog, JTextField.class, "From");
                    JTextField to = component(dialog, JTextField.class, "To");
                    assertFalse(range.isSelected());
                    assertEquals("1000", count.getText());
                    assertEquals("Last", order.getSelectedItem());
                    assertEquals("0x0000", from.getText());
                    assertFalse(from.isEnabled());
                    assertFalse(to.isEnabled());
                    order.setSelectedIndex(2);
                    assertFalse(count.isEnabled());
                    order.setSelectedIndex(0);
                    assertTrue(count.isEnabled());
                    count.setText("0");
                    button(dialog, "Create recording").doClick(0);
                    flushUiEvents();
                    assertFalse(workspace.session.recording.isRecording());
                    assertTrue(button(dialog, "Create recording").isEnabled());
                    assertTrue(logs.contains("Recording limit must be 1..1000000"));
                    range.doClick(0);
                    assertTrue(from.isEnabled());
                    assertTrue(to.isEnabled());
                    assertTrue(count.isEnabled());
                    count.setText("2");
                    from.setText("3");
                    to.setText("1");
                    button(dialog, "Create recording").doClick(0);
                    flushUiEvents();
                    assertFalse(workspace.session.recording.isRecording());
                    from.setText("1h");
                    to.setText("10b");
                    button(dialog, "Create recording").doClick(0);
                    flushUiEvents();

                    assertFalse(workspace.session.recording.isRecording());
                    InstructionRecording.Recording pending = workspace.session.recording.recordings().get(0);
                    assertTrue(pending.isPending());
                    assertEquals(InstructionRecording.Mode.LAST, pending.options().mode);
                    assertEquals(1, pending.options().range.from);
                    assertEquals(2, pending.options().range.through);
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    public void recordingFoldsNopsAcrossChangingAddressesAndRegistersAndUnfoldsEveryEvent() throws Exception {
        List<InstructionRecording.Event> events = new ArrayList<>();
        for (int i = 0; i < 3; i++)
            events.add(event(3617234 + i, 0x2FBA + i, "nop", "00", List.of(
                    changed("PC", 0x2FBA + i, 0x2FBB + i), changed("R", 0x5A + i, 0x5B + i)), true));
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                showRecording(workspace, events);
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");

                assertEquals(1, timeline.getRowCount());
                assertEquals(3, timeline.getColumnCount());
                assertEquals("Address", timeline.getColumnName(0));
                assertEquals("2FBA → 2FBC", timeline.getValueAt(0, 0));
                assertEquals("nop × 3", timeline.getValueAt(0, 1));
                assertEquals("PC=2FBA→2FBD R=5A→5D", timeline.getValueAt(0, 2));
                AbstractButton previous = button(workspace.panel, "Previous recording page");
                Container paging = previous.getParent();
                JLabel range = component(paging, JLabel.class, null);
                assertEquals("Page 1 · 2FBA – 2FBC", range.getText());
                paging.setSize(300, paging.getPreferredSize().height);
                paging.doLayout();
                int previousX = previous.getX();
                int rangeX = range.getX();
                paging.setSize(420, paging.getHeight());
                paging.doLayout();
                assertEquals(previousX, previous.getX());
                assertEquals(rangeX + 120, range.getX());
                timeline.setRowSelectionInterval(0, 0);
                String detail = component(workspace.panel, JTextPane.class, "Recorded instruction state").getText();
                assertTrue(detail.contains("PC\t2FBA → 2FBD"));
                assertTrue(detail.contains("R\t5A → 5D"));
                button(recordingPanel(workspace), "Fold identical repeats").doClick(0);

                assertEquals(3, timeline.getRowCount());
                assertEquals("2FBB", timeline.getValueAt(1, 0));
                timeline.setRowSelectionInterval(1, 1);
                assertTrue(component(workspace.panel, JTextPane.class, "Recorded instruction state")
                        .getText().startsWith("2FBB · nop\n"));
                assertEquals(events.size(), recordedEvents(workspace.session).size());
            });
        }
    }

    @Test
    public void recordingFoldingKeepsEncodingChangesSequenceGapsAndFailuresSeparate() throws Exception {
        List<InstructionRecording.Event> events = List.of(
                traceEvent(1, "NOP", "00", true), traceEvent(2, "NOP", "00", true),
                traceEvent(3, "NOP", "DD00", true), traceEvent(4, "INC A", "DD00", true),
                traceEvent(6, "INC A", "DD00", true), traceEvent(7, "INC A", "DD00", false),
                traceEvent(8, "INC A", "DD00", false), traceEvent(9, "INC A", "DD00", true));
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                showRecording(workspace, events);
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");

                assertEquals(7, timeline.getRowCount());
                assertEquals("NOP × 2", timeline.getValueAt(0, 1));
                assertEquals("NOP", timeline.getValueAt(1, 1));
                assertEquals("INC A", timeline.getValueAt(3, 1));
                assertEquals("INC A (failed)", timeline.getValueAt(4, 1));
                assertEquals("INC A (failed)", timeline.getValueAt(5, 1));
            });
        }
    }

    @Test
    public void singletonRecordingPreservesReadAndWriteRowsAtTheSameAddress() throws Exception {
        InstructionRecording.Event increment = event(1, 0, "INC (HL)", "34",
                List.of(access(false, "03", "03"), access(true, "03", "04")), true);
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                showRecording(workspace, List.of(increment));
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                timeline.setRowSelectionInterval(0, 0);
                String detail = component(workspace.panel, JTextPane.class, "Recorded instruction state").getText();

                assertTrue(detail.contains("READ 0003\t03"));
                assertTrue(detail.contains("WRITE 0003\t03 → 04"));
                assertEquals(2, component(workspace.panel, JComboBox.class, "Memory navigation").getItemCount());
            });
        }
    }

    @Test
    public void foldedRecordingPreservesAllMemoryAccessesAndEarlierWriteSearchWithinRun() throws Exception {
        List<InstructionRecording.Event> events = List.of(
                event(1, 0, "INC (HL)", "34", List.of(changed("A", 0, 1), access(false, "00", "00"), access(true, "00", "01")), true),
                event(2, 1, "INC (HL)", "34", List.of(changed("A", 1, 0), access(false, "01", "01"), access(true, "01", "02")), true));
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                showRecording(workspace, events);
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                timeline.setRowSelectionInterval(0, 0);
                JTextPane detail = component(workspace.panel, JTextPane.class, "Recorded instruction state");
                JComboBox<?> access = component(workspace.panel, JComboBox.class, "Memory navigation");

                assertEquals("A=0→0 WRITE 0003=00→01 WRITE 0003=01→02", timeline.getValueAt(0, 2));
                assertTrue(detail.getText().contains("0 → 0 (changed within run)"));
                assertTrue(detail.getText().contains("#1 · WRITE 0003\t= 00 → 01"));
                assertTrue(detail.getText().contains("#2 · WRITE 0003\t= 01 → 02"));
                assertEquals(4, access.getItemCount());
                assertTrue(detail.getText().contains("#1 · READ 0003\t= 00"));
                assertTrue(detail.getText().contains("#2 · READ 0003\t= 01"));
                access.setSelectedIndex(2);
                button(workspace.panel, "Find previous write").doClick(0);

                assertEquals(2, timeline.getRowCount());
                assertEquals(0, timeline.getSelectedRow());
                assertTrue(detail.getText().startsWith("0000 · INC (HL)\n"));
            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void findingNoPreviousWriteShowsATooltip() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                showRecording(workspace, List.of(
                        event(1, 0, "READ", "02", List.of(access(false, "01", "01")), true)));
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                timeline.setRowSelectionInterval(0, 0);
                JFrame frame = new JFrame();
                try {
                    frame.setContentPane(workspace.panel);
                    frame.setSize(900, 600);
                    frame.setVisible(true);
                    button(workspace.panel, "Find previous write").doClick(0);

                    JToolTip tooltip = component(frame, JToolTip.class, null);
                    assertTrue(tooltip.isShowing());
                    assertEquals("No previous write found in this recording", tooltip.getTipText());
                } finally {
                    frame.dispose();
                }
            });
        }
    }

    @Test
    public void findEarlierWriteLoadsItsPage() throws Exception {
        List<InstructionRecording.Event> events = new ArrayList<>();
        events.add(event(1, 0x042D, "WRITE", "01", List.of(access(true, "00", "01")), true));
        for (int i = 2; i <= InstructionRecording.PAGE_SIZE; i++) events.add(traceEvent(i, "NOP", "00", true));
        events.add(event(InstructionRecording.PAGE_SIZE + 1, 3, "READ", "02", List.of(access(false, "01", "01")), true));
        CountDownLatch found = new CountDownLatch(1);
        try (Workspace workspace = workspace(new byte[][]{new byte[4]}, 4, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                showRecording(workspace, events);
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                assertEquals(1, timeline.getRowCount());
                assertEquals("READ", timeline.getValueAt(0, 1));
                timeline.getModel().addTableModelListener(event -> {
                    if (timeline.getRowCount() > 0 && "WRITE".equals(timeline.getValueAt(0, 1))) found.countDown();
                });
                timeline.setRowSelectionInterval(0, 0);
                button(workspace.panel, "Find previous write").doClick(0);
            });
            assertTrue(found.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                assertEquals(0, timeline.getSelectedRow());
                AbstractButton next = button(workspace.panel, "Next recording page");
                JLabel range = component(next.getParent(), JLabel.class, null);
                assertEquals("Page 1 · 042D – 0000", range.getText());
                next.doClick(0);
                assertEquals("READ", timeline.getValueAt(0, 1));
                assertEquals("Page 2 · 0003 – 0003", range.getText());
            });
        }
    }

    @Test
    public void continuousRecordingBrowsesWholePagesFromFirstToLatest() throws Exception {
        int limit = InstructionRecording.DEFAULT_LIMIT;
        int pageSize = InstructionRecording.PAGE_SIZE;
        int tailSize = pageSize / 2;
        Path path = temporary.getRoot().toPath().resolve("continuous-pages.emutrace");
        try (Workspace workspace = workspace(new byte[][]{new byte[limit + pageSize]}, limit + pageSize, session -> {
        })) {
            JFrame frame = new JFrame();
            try {
                awaitRecordingPage(workspace, limit, tailSize, () -> {
                    frame.setAutoRequestFocus(false);
                    frame.setContentPane(workspace.panel);
                    frame.setSize(560, 420);
                    selectRecording(workspace);
                    frame.setVisible(true);
                    workspace.session.recording.prepare(path, null);
                    recordingPanel(workspace).refresh();
                    recordingControl(workspace).doClick(0);
                    for (int i = 0; i < limit + tailSize; i++) {
                        capture(workspace.session, event(i + 1, i, i % 2 == 0 ? "NOP" : "INC A", "", List.of(), true));
                    }
                });
                awaitRecordingPage(workspace, limit - pageSize, pageSize,
                        () -> button(workspace.panel, "Previous recording page").doClick(0));
                awaitRecordingPage(workspace, limit, tailSize, () -> {
                    JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                    JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, timeline);
                    scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
                    assertTrue(timeline.getVisibleRect().y > 0);
                    button(workspace.panel, "Next recording page").doClick(0);
                });
                SwingUtilities.invokeAndWait(() -> assertEquals(0,
                        component(workspace.panel, JTable.class, "Recorded instructions").getVisibleRect().y));
                awaitRecordingPage(workspace, 0, pageSize,
                        () -> button(workspace.panel, "First recording page").doClick(0));
                SwingUtilities.invokeAndWait(() -> {
                    AbstractButton first = button(workspace.panel, "First recording page");
                    assertFalse(first.isEnabled());
                    assertTrue(workspace.session.recording.isRecording());
                    JLabel range = component(first.getParent(), JLabel.class, null);
                    assertEquals("Page 1 · 0000 – 00F9", range.getText());
                });
                awaitRecordingPage(workspace, limit, tailSize,
                        () -> button(workspace.panel, "Latest recording page").doClick(0));
            } finally {
                SwingUtilities.invokeAndWait(frame::dispose);
            }
        }
    }

    @Test
    public void recordingTabBrowsesIndependentRecordingsWithoutChangingLiveMachine() throws Exception {
        InstructionRecording.Event first =
                event(1, 0, "INC A", "3C", List.of(changed("A", 1, 2)), true);
        InstructionRecording.Event second =
                event(2, 1, "NOP", "00", List.of(), true);
        try (Workspace workspace = workspace(new byte[][]{{0, 0}}, 2, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                selectRecording(workspace);
                assertEquals(0, component(workspace.panel, JTable.class, "Recorded instructions").getRowCount());
                workspace.session.startRecording(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 1024, null));
                capture(workspace.session, first);
                recordingPanel(workspace).refresh();
                button(workspace.panel, "Stop recording").doClick(0);
                flushUiEvents();
                JTable timeline = component(workspace.panel, JTable.class, "Recorded instructions");
                timeline.setRowSelectionInterval(0, 0);
                assertTrue(component(workspace.panel, JTextPane.class, "Recorded instruction state")
                        .getText().contains("A\t1 → 2"));

                workspace.session.startRecording(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 1024, null));
                capture(workspace.session, second);
                recordingPanel(workspace).refresh();
                button(workspace.panel, "Stop recording").doClick(0);
                flushUiEvents();
                JComboBox<?> recordings = component(workspace.panel, JComboBox.class, "Recording");
                assertEquals(2, recordings.getItemCount());
                assertEquals(1, timeline.getRowCount());
                assertEquals("NOP", timeline.getValueAt(0, 1));
                recordings.setSelectedIndex(0);

                assertEquals(1, timeline.getRowCount());
                assertEquals("INC A", timeline.getValueAt(0, 1));
                assertNull(findComponent(workspace.panel, AbstractButton.class, "Open recording…"));
                assertNull(findComponent(workspace.panel, AbstractButton.class, "History filters"));
            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void instructionPopupTogglesBreakpointAtRightClickedAddress() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[8]}, 8, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                workspace.table.setRowSelectionInterval(0, 0);
                int address = workspace.table.instructionModel().getLocationAt(2);
                java.awt.Rectangle cell = workspace.table.getCellRect(2, 0, true);
                java.awt.event.MouseEvent click = new java.awt.event.MouseEvent(workspace.table,
                        java.awt.event.MouseEvent.MOUSE_PRESSED, 0, 0, cell.x + 1, cell.y + 1,
                        1, false, java.awt.event.MouseEvent.BUTTON3);

                for (java.awt.event.MouseListener listener : workspace.table.getMouseListeners())
                    listener.mousePressed(click);
                JPopupMenu popup = workspace.table.getComponentPopupMenu();
                for (javax.swing.event.PopupMenuListener listener : popup.getPopupMenuListeners())
                    listener.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup));
                JMenuItem toggle = component(popup, JMenuItem.class, "Set breakpoint");
                toggle.doClick(0);
                flushUiEvents();

                assertTrue(workspace.session.isBreakpointSet(address));
                assertFalse(workspace.session.isBreakpointSet(0));
                assertEquals(1, workspace.breakpointChanges.get());
                assertNull(findComponent(popup, JMenuItem.class, "Pin inspection"));
                assertTrue(workspace.panel.isInstructionView());

                for (javax.swing.event.PopupMenuListener listener : popup.getPopupMenuListeners())
                    listener.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup));
                assertEquals("Unset breakpoint", toggle.getText());
                toggle.doClick(0);
                flushUiEvents();

                assertFalse(workspace.session.isBreakpointSet(address));
                assertEquals(2, workspace.breakpointChanges.get());
                for (javax.swing.event.PopupMenuListener listener : popup.getPopupMenuListeners())
                    listener.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup));
                assertEquals("Set breakpoint", toggle.getText());
            });
        }
    }

    @Test
    public void instructionPopupDisablesBreakpointWithoutSelectionOrWhileRunning() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0}}, 2, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                workspace.table.clearSelection();
                JPopupMenu popup = workspace.table.getComponentPopupMenu();

                for (javax.swing.event.PopupMenuListener listener : popup.getPopupMenuListeners())
                    listener.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup));

                JMenuItem toggle = component(popup, JMenuItem.class, "Set breakpoint");
                assertFalse(toggle.isEnabled());

                workspace.table.setRowSelectionInterval(0, 0);
            });
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            SwingUtilities.invokeAndWait(() -> {
                JPopupMenu popup = workspace.table.getComponentPopupMenu();
                JMenuItem toggle = component(popup, JMenuItem.class, "Set breakpoint");
                for (javax.swing.event.PopupMenuListener listener : popup.getPopupMenuListeners())
                    listener.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(popup));

                assertFalse(toggle.isEnabled());
                toggle.doClick(0);
                flushUiEvents();
                assertEquals(0, workspace.breakpointChanges.get());
            });
        }
    }

    @Test
    public void instructionViewUsesInstructionModelDirectlyForCustomColumns() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0}}, 2, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                DebugTableModel model = workspace.table.instructionModel();
                model.setDebuggerColumns(List.of(net.emustudio.emulib.application.ui.debugger.DebuggerColumn
                        .text("renamed", address -> "custom")));
                assertSame(model, workspace.table.getModel());
                assertEquals("label", workspace.table.getColumnName(0));
                assertEquals("renamed", workspace.table.getColumnName(1));
            });
        }
    }

    @Test
    public void newAnnotationUsesDialogInsteadOfInlineEditor() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0}}, 2, session -> {
        })) {
            java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                Container annotations = (Container) tabs.getSelectedComponent();
                assertNull(findComponent(annotations, JButton.class, "Save annotation"));
                assertFalse(button(annotations, "Edit selected annotation").isEnabled());
                Timer timer = new Timer(100, event -> {
                    for (java.awt.Window window : java.awt.Window.getWindows()) {
                        if (!(window instanceof JDialog) || !window.isShowing()
                                || !"New annotation".equals(((JDialog) window).getTitle())) continue;
                        ((Timer) event.getSource()).stop();
                        try {
                            JLabel label = component((Container) window, JLabel.class, "Label");
                            ((JTextField) label.getLabelFor()).setText("entry");
                            JLabel type = component((Container) window, JLabel.class, "Type");
                            JComboBox<?> kind = (JComboBox<?>) type.getLabelFor();
                            assertEquals(2, kind.getItemCount());
                            assertEquals("Code", kind.getItemAt(0));
                            assertEquals("Data", kind.getItemAt(1));
                            assertEquals("Code", kind.getSelectedItem());
                            JLabel address = component((Container) window, JLabel.class, "From:");
                            ((JTextField) address.getLabelFor()).setText("0x0001");
                            JLabel end = component((Container) window, JLabel.class, "To:");
                            ((JTextField) end.getLabelFor()).setText("0x0001");
                            assertNull(findComponent((Container) window, JButton.class, "Cancel"));
                            button((Container) window, "Save annotation").doClick(0);
                        } catch (Throwable error) {
                            failure.set(error);
                            window.dispose();
                        }
                    }
                });
                timer.start();
                button(annotations, "Annotate inspected address").doClick(0);
                timer.stop();
            });
            if (failure.get() != null) throw new AssertionError(failure.get());
            assertEquals("entry", workspace.session.annotations().get(1).label);
            assertEquals("CODE", workspace.session.annotations().get(1).kind);
        }
    }

    @Test
    public void listingToolbarShowsAllAnnotationsWhenEmptySearchIsClicked() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[16]}, 16, session -> {
        })) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 3, 4, "first", "CODE"));
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 8, 9, "second", "DATA"));
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                Container listing = (Container) tabs.getSelectedComponent();
                JTextField search = component(listing, JTextField.class, "Search annotations");
                JToolBar toolbar = (JToolBar) SwingUtilities.getAncestorOfClass(JToolBar.class, search);
                assertSame(toolbar, SwingUtilities.getAncestorOfClass(JToolBar.class, button(listing, "Save annotations")));
                assertNull(findComponent(listing, JLabel.class, "Search annotations"));
                JFrame frame = new JFrame();
                try {
                    frame.setContentPane(workspace.panel);
                    frame.setSize(900, 600);
                    frame.setVisible(true);
                    search.dispatchEvent(new java.awt.event.MouseEvent(search, java.awt.event.MouseEvent.MOUSE_CLICKED,
                            0, 0, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1));
                    JPopupMenu popup = search.getComponentPopupMenu();
                    assertTrue(popup.isVisible());
                    JList<?> results = component(popup, JList.class, "Annotations");
                    assertEquals(2, results.getModel().getSize());
                    assertEquals("first", ((MemoryAnnotations.Entry) results.getModel().getElementAt(0)).text);
                    assertEquals("second", ((MemoryAnnotations.Entry) results.getModel().getElementAt(1)).text);
                    results.setSelectedIndex(1);
                    java.awt.Rectangle selected = results.getCellBounds(1, 1);
                    results.dispatchEvent(new java.awt.event.MouseEvent(results, java.awt.event.MouseEvent.MOUSE_CLICKED,
                            0, 0, selected.x + 2, selected.y + 2, 1, false, java.awt.event.MouseEvent.BUTTON1));
                    assertFalse(popup.isVisible());
                    assertEquals(8, workspace.table.instructionModel().getLocationAt(workspace.table.getSelectedRow()));
                } finally {
                    frame.dispose();
                }
            });
        }
    }

    @Test
    public void annotationSearchKeyboardPreviewsThenActivatesTheChosenResult() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[16]}, 16, session -> {
        })) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 3, 4, "first", "CODE"));
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 8, 9, "second", "DATA"));
            List<Integer> visits = new ArrayList<>();
            JFrame frame = new JFrame();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    frame.setContentPane(workspace.panel);
                    frame.setSize(560, 420);
                    frame.setVisible(true);
                    JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                    tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                    workspace.panel.setAddressSelectionListener(visits::add);
                    JTextField search = component(workspace.panel, JTextField.class, "Search annotations");
                    JPopupMenu popup = search.getComponentPopupMenu();
                    JList<?> results = component(popup, JList.class, "Annotations");

                    pressKey(search, "DOWN");
                    pressKey(search, "DOWN");

                    assertTrue(popup.isVisible());
                    assertEquals(1, results.getSelectedIndex());
                    assertTrue(visits.isEmpty());

                    search.postActionEvent();

                    assertFalse(popup.isVisible());
                    assertEquals(List.of(8), visits);
                    assertEquals(8, workspace.table.instructionModel().getLocationAt(workspace.table.getSelectedRow()));

                    pressKey(search, "UP");
                    assertTrue(popup.isVisible());
                    assertEquals(0, results.getSelectedIndex());
                    pressKey(search, "ESCAPE");
                    assertFalse(popup.isVisible());
                    assertEquals(List.of(8), visits);
                    assertEquals("", search.getText());

                    pressKey(search, "DOWN");
                    search.postActionEvent();
                    pressKey(search, "DOWN");
                    pressKey(search, "UP");
                    search.postActionEvent();
                    assertFalse(popup.isVisible());
                    assertEquals(List.of(8, 8, 3), visits);
                });
            } finally {
                SwingUtilities.invokeAndWait(frame::dispose);
            }
        }
    }

    @Test
    public void annotationSearchHandlesEmptyResultsAndClosesWithTheWorkspace() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[16]}, 16, session -> {
        })) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 3, 4, "first", "CODE"));
            List<Integer> visits = new ArrayList<>();
            JFrame frame = new JFrame();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    frame.setContentPane(workspace.panel);
                    frame.setSize(560, 420);
                    frame.setVisible(true);
                    JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                    tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                    workspace.panel.setAddressSelectionListener(visits::add);
                    JTextField search = component(workspace.panel, JTextField.class, "Search annotations");
                    JPopupMenu popup = search.getComponentPopupMenu();

                    search.setText("missing");
                    pressKey(search, "DOWN");
                    pressKey(search, "UP");
                    search.postActionEvent();

                    assertEquals(0, component(popup, JList.class, "Annotations").getModel().getSize());
                    assertTrue(visits.isEmpty());
                    pressKey(search, "ESCAPE");
                    assertEquals("missing", search.getText());

                    search.setText("");
                    pressKey(search, "DOWN");
                    assertTrue(popup.isVisible());
                    workspace.panel.close();

                    assertFalse(popup.isVisible());
                    search.postActionEvent();
                    search.setText("first");
                    search.dispatchEvent(new java.awt.event.MouseEvent(search, java.awt.event.MouseEvent.MOUSE_CLICKED,
                            0, 0, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1));
                    assertFalse(popup.isVisible());
                    assertTrue(visits.isEmpty());
                });
            } finally {
                SwingUtilities.invokeAndWait(frame::dispose);
            }
        }
    }

    @Test
    public void searchingNavigatesToDistantAnnotation() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[16]}, 16, session -> {
        })) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 12, 14, "buffer", "DATA"));
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                assertEquals(-1, tabs.indexOfTab("Annotations"));
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                Container panel = (Container) tabs.getSelectedComponent();
                AbstractButton edit = button(panel, "Edit selected annotation");
                AbstractButton delete = button(panel, "Delete selected annotation");
                assertFalse(edit.isEnabled());
                assertFalse(delete.isEnabled());
                for (String name : List.of("Annotate inspected address", "Edit selected annotation",
                        "Delete selected annotation", "Open annotations", "Save annotations")) {
                    AbstractButton action = button(panel, name);
                    assertTrue(action.getText() == null || action.getText().isEmpty());
                    assertNotNull(action.getIcon());
                }

                JTextField search = component(panel, JTextField.class, "Search annotations");
                search.setText("buffer");
                DebugTableModel listing = workspace.table.instructionModel();
                search.postActionEvent();
                assertEquals(12, listing.getLocationAt(workspace.table.getSelectedRow()));
                assertEquals("Debugger", tabs.getTitleAt(tabs.getSelectedIndex()));
                assertTrue(edit.isEnabled());
                assertTrue(delete.isEnabled());
            });
        }
    }

    @Test
    public void annotationsCanBeCreatedAndEditedWhileCpuRuns() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[8]}, 8, session -> {
        })) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                assertTrue(button(workspace.panel, "Annotate inspected address").isEnabled());
                editAnnotationDialog(workspace.panel, "New annotation", "Annotate inspected address", dialog -> {
                    annotationField(dialog, "From:").setText("0x0002");
                    annotationField(dialog, "To:").setText("0x0003");
                    annotationField(dialog, "Label").setText("live");
                });
            });
            SwingUtilities.invokeAndWait(() -> {
                JTextField search = component(workspace.panel, JTextField.class, "Search annotations");
                assertTrue(search.isEnabled());
                JList<?> results = component(search.getComponentPopupMenu(), JList.class, "Annotations");
                assertEquals(1, results.getModel().getSize());
                results.setSelectedIndex(0);
                assertTrue(button(workspace.panel, "Edit selected annotation").isEnabled());
                assertTrue(button(workspace.panel, "Delete selected annotation").isEnabled());
                editAnnotationDialog(workspace.panel, "Edit annotation", "Edit selected annotation", dialog ->
                        annotationField(dialog, "Label").setText("updated live"));
            });
            assertEquals("updated live", workspace.session.annotations().get(2).label);
            assertEquals(4, workspace.session.annotations().get(2).end);
            assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());
        }
    }

    @Test
    public void annotationToolbarSavesAndOpensUserAnnotations() throws Exception {
        Path file = temporary.getRoot().toPath().resolve("annotations.properties");
        try (Workspace workspace = workspace(new byte[][]{new byte[16]}, 16, session -> {
        })) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 3, 5, "buffer", "DATA"));
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            SwingUtilities.invokeAndWait(() -> chooseAnnotationFile(workspace.panel, "Save annotations", file));
            assertTrue(java.nio.file.Files.isRegularFile(file));
            workspace.session.annotations().entries().forEach(workspace.session.annotations()::remove);

            SwingUtilities.invokeAndWait(() -> chooseAnnotationFile(workspace.panel, "Open annotations", file));
            SwingUtilities.invokeAndWait(() -> chooseAnnotationFile(workspace.panel, "Open annotations", file));

            assertEquals("buffer", workspace.session.annotations().get(3).label);
            assertEquals(1, workspace.session.annotations().entries().size());
        }
    }

    @Test
    public void annotationNavigationReplacesUnsavedDraftAndEscapeClosesEditor() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0}}, 2, session -> {
        })) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 1, 2, "saved", "CODE"));
            List<Integer> visits = new ArrayList<>();
            java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                workspace.panel.setAddressSelectionListener(visits::add);
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                Container annotations = (Container) tabs.getSelectedComponent();
                Timer timer = new Timer(100, event -> {
                    for (java.awt.Window window : java.awt.Window.getWindows()) {
                        if (!(window instanceof JDialog) || !window.isShowing()
                                || !"New annotation".equals(((JDialog) window).getTitle())) continue;
                        ((Timer) event.getSource()).stop();
                        try {
                            JLabel label = component((Container) window, JLabel.class, "Label");
                            ((JTextField) label.getLabelFor()).setText("discarded");
                            JTextField search = component(annotations, JTextField.class, "Search annotations");
                            search.setText("saved");
                            JList<?> results = component(search.getComponentPopupMenu(), JList.class, "Annotations");
                            results.setSelectedIndex(0);
                            search.postActionEvent();

                            assertEquals(0, results.getSelectedIndex());
                            assertTrue(button(annotations, "Edit selected annotation").isEnabled());
                            assertTrue(button(annotations, "Delete selected annotation").isEnabled());
                            assertEquals(List.of(1), visits);
                            assertEquals("saved", ((JTextField) label.getLabelFor()).getText());

                            JRootPane root = ((JDialog) window).getRootPane();
                            KeyStroke escape = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0);
                            Object action = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape);
                            root.getActionMap().get(action).actionPerformed(new java.awt.event.ActionEvent(root, 0, "escape"));
                        } catch (Throwable error) {
                            failure.set(error);
                            window.dispose();
                        }
                    }
                });
                timer.start();
                button(annotations, "Annotate inspected address").doClick(0);
                timer.stop();
            });
            if (failure.get() != null) throw new AssertionError(failure.get());
            assertNull(workspace.session.annotations().get(0));
        }
    }

    @Test
    public void annotationEditorCreatesAndEditsOverlappingRangesIndependently() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{new byte[8], new byte[8]}, 8, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                tabs.setSelectedIndex(tabs.indexOfTab("Debugger"));
                Container panel = (Container) tabs.getSelectedComponent();
                editAnnotationDialog(panel, "New annotation", "Annotate inspected address", dialog -> {
                    annotationField(dialog, "From:").setText("0x0001");
                    annotationField(dialog, "To:").setText("0x0004");
                    annotationField(dialog, "Label").setText("first");
                });
                editAnnotationDialog(panel, "New annotation", "Annotate inspected address", dialog -> {
                    annotationField(dialog, "From:").setText("0x0002");
                    annotationField(dialog, "To:").setText("0x0005");
                    annotationField(dialog, "Label").setText("second");
                });
                JTextField search = component(panel, JTextField.class, "Search annotations");
                @SuppressWarnings("unchecked") JList<MemoryAnnotations.Entry> list = component(search.getComponentPopupMenu(), JList.class, "Annotations");
                assertEquals(2, list.getModel().getSize());
                int firstRow = list.getModel().getElementAt(0).text.equals("first") ? 0 : 1;
                list.setSelectedIndex(firstRow);
                editAnnotationDialog(panel, "Edit annotation", "Edit selected annotation", dialog -> {
                    annotationField(dialog, "To:").setText("0x0006");
                    annotationField(dialog, "Label").setText("updated");
                });
            });

            List<UserAnnotations.Entry> entries = workspace.session.annotations().entries();
            assertEquals(2, entries.size());
            UserAnnotations.Entry updated = entries.stream().filter(entry -> entry.label.equals("updated")).findFirst().orElseThrow();
            UserAnnotations.Entry second = entries.stream().filter(entry -> entry.label.equals("second")).findFirst().orElseThrow();
            assertEquals(1, updated.address);
            assertEquals(7, updated.end);
            assertEquals(2, second.address);
            assertEquals(6, second.end);
        }
    }

    @Test
    public void memoryInspectionTabAndControlsAreAbsent() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0}}, 2, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                assertEquals(-1, tabs.indexOfTab("Memory"));
                for (String name : List.of("Inspect address", "Find strings", "Show source"))
                    assertNull(name, findComponent(workspace.panel, AbstractButton.class, name));
                assertNotNull(workspace.panel.watchesPanel());
                assertEquals(-1, tabs.indexOfTab("Annotations"));
            });
        }
    }

    @Test
    public void rapidExecutionSnapshotsKeepThePublishedWatchRowsStable() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0}}, 2, session -> {
            session.editWatches(expressions -> expressions.add("A"));
            session.update(() -> {
            });
        })) {
            AtomicInteger changes = new AtomicInteger();
            SwingUtilities.invokeAndWait(() -> {
                JTable values = component(workspace.panel.watchesPanel(), JTable.class, "Watch expressions and values");
                values.getModel().addTableModelListener(event -> changes.incrementAndGet());
                for (int i = 0; i < 100; i++) workspace.machine.execution.step().join();
            });
            SwingUtilities.invokeAndWait(() -> {
            });
            SwingUtilities.invokeAndWait(() -> {
                JTable values = component(workspace.panel.watchesPanel(), JTable.class, "Watch expressions and values");
                assertEquals(1, values.getRowCount());
                assertEquals("A = 0x0", renderedRowTooltip(values, 0));
                assertEquals(0, changes.get());
            });
        }
    }

    @Test
    public void browsingAnAddressChangesSelectionWithoutMovingCpu() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{1, 2, 3}, {4, 5, 3}}, 2, session -> {
        })) {
            List<Integer> selections = new ArrayList<>();
            SwingUtilities.invokeAndWait(() -> {
                workspace.panel.setAddressSelectionListener(selections::add);
                workspace.panel.navigate(1);

                assertTrue(workspace.panel.isInstructionView());
                assertEquals("Instruction listing", workspace.table.getAccessibleContext().getAccessibleName());
            });

            assertEquals(List.of(1), selections);
            verify(workspace.machine.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void navigationRejectsAddressesOutsideMemory() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{1, 2}}, 2, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                assertThrows(IllegalArgumentException.class, () -> workspace.panel.navigate(-1));
                assertThrows(IllegalArgumentException.class, () -> workspace.panel.navigate(2));
                assertTrue(workspace.panel.isInstructionView());
            });
        }
    }

    @Test
    public void executionDisablesTableWithoutHidingInstructionListing() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{1, 2}}, 2, session -> {
        })) {
            Icon[] marker = new Icon[1];
            SwingUtilities.invokeAndWait(() -> {
                DebugTableModel model = workspace.table.instructionModel();
                int pcRow = java.util.stream.IntStream.range(0, model.getRowCount())
                        .filter(model::isRowAtCurrentInstruction).findFirst().orElseThrow();
                int addressColumn = workspace.table.getColumnModel().getColumnIndex("address");
                JLabel paused = (JLabel) workspace.table.prepareRenderer(
                        workspace.table.getCellRenderer(pcRow, addressColumn), pcRow, addressColumn);
                marker[0] = paused.getIcon();
                assertEquals(CURRENT_POSITION_BACKGROUND, paused.getBackground());
                assertEquals("Current instruction (PC)", paused.getToolTipText());
            });
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            SwingUtilities.invokeAndWait(() -> {
                DebugTableModel model = workspace.table.instructionModel();
                int pcRow = java.util.stream.IntStream.range(0, model.getRowCount())
                        .filter(row -> model.getLocationAt(row) == 0).findFirst().orElseThrow();
                int addressColumn = workspace.table.getColumnModel().getColumnIndex("address");
                assertFalse(model.isRowAtCurrentInstruction(pcRow));
                JLabel running = (JLabel) workspace.table.prepareRenderer(
                        workspace.table.getCellRenderer(pcRow, addressColumn), pcRow, addressColumn);
                assertNotSame(marker[0], running.getIcon());
                assertNotEquals(CURRENT_POSITION_BACKGROUND, running.getBackground());
                assertNull(running.getToolTipText());
                assertFalse(workspace.table.isEnabled());
                assertTrue(workspace.table.isVisible());
                for (String name : List.of("Edit selected annotation", "Delete selected annotation"))
                    assertFalse(name, button(workspace.panel, name).isEnabled());
                for (String name : List.of("Annotate inspected address", "Open annotations", "Save annotations"))
                    assertTrue(name, button(workspace.panel, name).isEnabled());
                assertTrue(component(workspace.panel, JTextField.class, "Search annotations").isEnabled());
            });
            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            SwingUtilities.invokeAndWait(() -> {
                DebugTableModel model = workspace.table.instructionModel();
                int pcRow = java.util.stream.IntStream.range(0, model.getRowCount())
                        .filter(row -> model.getLocationAt(row) == 0).findFirst().orElseThrow();
                int addressColumn = workspace.table.getColumnModel().getColumnIndex("address");
                assertTrue(model.isRowAtCurrentInstruction(pcRow));
                JLabel resumed = (JLabel) workspace.table.prepareRenderer(
                        workspace.table.getCellRenderer(pcRow, addressColumn), pcRow, addressColumn);
                assertSame(marker[0], resumed.getIcon());
                assertEquals(CURRENT_POSITION_BACKGROUND, resumed.getBackground());
                assertEquals("Current instruction (PC)", resumed.getToolTipText());
                workspace.panel.showInstructions();
                assertTrue(workspace.table.isVisible());
                assertTrue(workspace.table.isEnabled());


                assertFalse(button(workspace.panel, "Edit selected annotation").isEnabled());
                assertFalse(button(workspace.panel, "Delete selected annotation").isEnabled());

            });
        }
    }

    @Test
    public void debuggerTabsExcludeBreakpointManagerAndRetainExistingBreakpoints() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0, 0}}, 3, session -> {
            session.setBreakpoint(1, true);
        })) {
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                assertEquals(List.of("Debugger", "Recording"),
                        java.util.stream.IntStream.range(0, tabs.getTabCount())
                                .mapToObj(tabs::getTitleAt).collect(java.util.stream.Collectors.toList()));
                assertNull(findComponent(workspace.panel, JList.class, "Breakpoints"));
                assertEquals(List.of(1), List.copyOf(workspace.session.config.getBreakpoints()));
            });
        }
    }

    @Test
    public void executionControlsUseCpuVisibleAddresses() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0}, {0, 0}}, 2, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(workspace.panel.applyBreakpointRequest(new BreakpointDialog.Request(
                        BreakpointDialog.Operation.SET, 0)));
                flushUiEvents();
                assertTrue(workspace.session.isBreakpointSet(0));

            });
        }
    }

    @Test
    public void instructionRowsShowLabelFirstAndBreakpointsAsBoldText() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{1, 2}}, 2, session -> {
            try {
                session.annotations().add(new UserAnnotations.Entry(0, "start", "CODE"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        })) {
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(workspace.table.getColumnCount(), workspace.table.getModel().getColumnCount());
                assertEquals(List.of("label", "address", "instruction", "opcode", "flow"),
                        java.util.stream.IntStream.range(0, workspace.table.getColumnCount())
                                .mapToObj(workspace.table::getColumnName).collect(java.util.stream.Collectors.toList()));
                assertEquals("", workspace.table.getValueAt(0, 0));
                for (int col = 0; col < workspace.table.getColumnCount(); col++) {
                    String name = workspace.table.getColumnName(col);
                    assertFalse(List.of("bp", "Label", "Comment").contains(name));
                    assertTrue(workspace.table.getColumnModel().getColumn(col).getMinWidth()
                            < workspace.table.getColumnModel().getColumn(col).getPreferredWidth());
                }
                assertEquals(JTable.AUTO_RESIZE_OFF, workspace.table.getAutoResizeMode());
                java.awt.Rectangle cell = workspace.table.getCellRect(1, 0, true);
                java.awt.event.MouseEvent hover = new java.awt.event.MouseEvent(workspace.table,
                        java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, cell.x + 1, cell.y + 1, 0, false);
                assertEquals("start", workspace.table.getToolTipText(hover));
                assertTrue(workspace.panel.applyBreakpointRequest(new BreakpointDialog.Request(
                        BreakpointDialog.Operation.SET, 0)));
                flushUiEvents();
                JComponent rendered = (JComponent) workspace.table.prepareRenderer(
                        workspace.table.getCellRenderer(1, 0), 1, 0);
                assertTrue(rendered.getFont().isBold());
            });
        }
    }

    @Test
    public void instructionRowsAndTooltipsCoverAnnotationRangeWithStableColors() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0, 0}}, 3, session -> {
            try {
                session.annotations().add(new UserAnnotations.Entry(-1, 0, 2, "range", "CODE"));
                session.annotations().add(new UserAnnotations.Entry(-1, 1, 2, "inner", "CODE"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        })) {
            SwingUtilities.invokeAndWait(() -> {
                workspace.table.instructionModel().setMaxRows(7);
                java.awt.Rectangle first = workspace.table.getCellRect(3, 0, true);
                java.awt.event.MouseEvent hoverFirst = new java.awt.event.MouseEvent(workspace.table,
                        java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, first.x + 1, first.y + 1, 0, false);
                assertEquals("range", workspace.table.getToolTipText(hoverFirst));
                java.awt.Color lane = java.awt.Color.getHSBColor(Math.floorMod((0 * 31 + 2) * 0x9E3779B9, 360) / 360f, .55f, .78f);
                java.awt.Color base = workspace.table.getBackground();
                java.awt.Color expected = new java.awt.Color((lane.getRed() * 28 + base.getRed() * 227 + 127) / 255,
                        (lane.getGreen() * 28 + base.getGreen() * 227 + 127) / 255,
                        (lane.getBlue() * 28 + base.getBlue() * 227 + 127) / 255);
                assertEquals(expected, workspace.table.createToolTip().getBackground());

                java.awt.Rectangle second = workspace.table.getCellRect(4, 0, true);
                java.awt.event.MouseEvent hoverSecond = new java.awt.event.MouseEvent(workspace.table,
                        java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, second.x + 1, second.y + 1, 0, false);
                assertEquals("range | inner", workspace.table.getToolTipText(hoverSecond));
                assertNotEquals(expected, workspace.table.createToolTip().getBackground());
                java.awt.Color overlap = workspace.table.createToolTip().getBackground();
                workspace.table.clearSelection();
                for (int col = 0; col < workspace.table.getColumnCount(); col++) {
                    assertEquals(overlap, workspace.table.prepareRenderer(
                            workspace.table.getCellRenderer(4, col), 4, col).getBackground());
                    assertEquals(workspace.table.getBackground(), workspace.table.prepareRenderer(
                            workspace.table.getCellRenderer(5, col), 5, col).getBackground());
                }

                workspace.table.setRowSelectionInterval(4, 4);
                assertEquals(workspace.table.getSelectionBackground(), workspace.table.prepareRenderer(
                        workspace.table.getCellRenderer(4, 0), 4, 0).getBackground());
                assertEquals(CURRENT_POSITION_BACKGROUND, workspace.table.prepareRenderer(
                        workspace.table.getCellRenderer(3, 0), 3, 0).getBackground());

                java.awt.Rectangle third = workspace.table.getCellRect(5, 0, true);
                java.awt.event.MouseEvent hoverThird = new java.awt.event.MouseEvent(workspace.table,
                        java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, third.x + 1, third.y + 1, 0, false);
                assertNull(workspace.table.getToolTipText(hoverThird));
            });
        }
    }

    @Test
    public void setAndUnsetRequestsOnlyEditTheBreakpoint() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{1, 2}}, 2, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(workspace.panel.applyBreakpointRequest(new BreakpointDialog.Request(
                        BreakpointDialog.Operation.SET, 1)));
                flushUiEvents();
                assertTrue(workspace.session.isBreakpointSet(1));
                assertTrue(workspace.panel.isInstructionView());
                assertEquals(1, workspace.breakpointChanges.get());

                assertTrue(workspace.panel.applyBreakpointRequest(new BreakpointDialog.Request(
                        BreakpointDialog.Operation.UNSET, 1)));
                flushUiEvents();
                assertFalse(workspace.session.isBreakpointSet(1));
                assertEquals(2, workspace.breakpointChanges.get());
            });
        }
    }

    @Test
    public void invalidBreakpointRequestLogsErrorWithoutChangingRules() throws Exception {
        try (LogCapture logs = new LogCapture(DebuggerPanel.class);
             Workspace workspace = workspace(new byte[][]{{1, 2}}, 2, session -> {
             })) {
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(workspace.panel.applyBreakpointRequest(new BreakpointDialog.Request(
                        BreakpointDialog.Operation.SET, 2)));
                assertTrue(workspace.session.config.getBreakpoints().isEmpty());
                assertEquals(0, workspace.breakpointChanges.get());
            });
            assertTrue(logs.contains("Address outside CPU"));
        }
    }

    @Test
    public void closingPanelDetachesItsListenerWhileSessionRemainsUsable() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0}}, 1, session -> {
        })) {
            SwingUtilities.invokeAndWait(() -> {
                workspace.panel.close();
                workspace.panel.close();
            });
            clearInvocations(workspace.machine.debug);
            workspace.machine.execution.step().join();
            SwingUtilities.invokeAndWait(() -> {
            });
            verify(workspace.machine.debug, never()).compile(anyString());
            workspace.session.requirePaused();
        }
    }

    @Test
    public void breakpointHitsFollowTheNextPc() throws Exception {
        AtomicInteger pc = new AtomicInteger(1);
        try (Workspace workspace = workspace(new byte[][]{{0, 0, 0, 0}}, 4,
                session -> {
                    when(net.emustudio.application.TestCpu.context(session.cpu).getInstructionLocation()).thenAnswer(call -> pc.get());
                    session.setBreakpoint(1, true);
                })) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(workspace.session.beforeStep());
                workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(workspace.panel.isInstructionView());
                assertEquals(1, workspace.table.instructionModel().getLocationAt(workspace.table.getSelectedRow()));
            });

            SwingUtilities.invokeAndWait(() -> {
                pc.set(2);
                workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(2, workspace.table.instructionModel().getLocationAt(workspace.table.getSelectedRow()));
            });

            SwingUtilities.invokeAndWait(() -> {
                pc.set(3);
                workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(3, workspace.table.instructionModel().getLocationAt(workspace.table.getSelectedRow()));
            });
            SwingUtilities.invokeAndWait(() -> workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK));
            SwingUtilities.invokeAndWait(() -> assertEquals(3, workspace.table.instructionModel().getLocationAt(workspace.table.getSelectedRow())));
        }
    }

    @Test
    public void goToSourcePopupUsesSelectedInstruction() throws Exception {
        try (Workspace workspace = workspace(new byte[][]{{0, 0, 0}}, 3, session -> {
        })) {
            net.emustudio.emulib.plugin.compiler.SourceCodePosition position =
                    mock(net.emustudio.emulib.plugin.compiler.SourceCodePosition.class);
            workspace.session.annotationEngine.put(new net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry(
                    1, 0, 1, 2, "source", "", position));

            SwingUtilities.invokeAndWait(() -> {
                workspace.panel.navigate(1);
                component(workspace.table.getComponentPopupMenu(), JMenuItem.class, "Go to source").doClick(0);
            });

            assertSame(position, workspace.sourcePosition.get());
        }
    }

    private Workspace workspace(byte[][] banks, int common, Configuration configure) throws Exception {
        return workspace(banks, common, null, configure);
    }

    private Workspace workspace(byte[][] banks, int common, Config settings, Configuration configure) throws Exception {
        Workspace workspace = new Workspace();
        workspace.machine = new DebuggerTestMachine(banks, common);
        Decoder decoder = mock(Decoder.class);
        when(decoder.decode(anyInt())).thenAnswer(call ->
                instruction(call.getArgument(0)));
        when(workspace.machine.cpu.getDecoder()).thenReturn(decoder);
        workspace.session = workspace.machine.session(settings);
        configure.accept(workspace.session);
        try {
            SwingUtilities.invokeAndWait(() -> {
                DebugTableModel model = new DebugTableModel();
                model.setCPU(workspace.machine.cpu, net.emustudio.application.TestCpu.context(workspace.machine.cpu));
                model.setMaxRows(3);
                workspace.table = new DebugTableImpl(model);
                JScrollPane scroll = new JScrollPane(workspace.table);
                JPanel instructions = new JPanel(new BorderLayout());
                instructions.add(scroll);
                workspace.panel = new DebuggerPanel(workspace.session, workspace.machine.execution, workspace.table, instructions,
                        workspace.sourcePosition::set, workspace.breakpointChanges::incrementAndGet,
                        new EmuStudioGui());
                PagesPanel pages = PagesPanel.create(model, mock(net.emustudio.emulib.application.ui.Dialogs.class), new EmuStudioGui());
                instructions.add(pages, BorderLayout.SOUTH);
                workspace.panel.addInstructionAnnotations(pages.toolbar());
            });
            SwingUtilities.invokeAndWait(() -> {
            });
            return workspace;
        } catch (Exception | AssertionError failure) {
            workspace.close();
            throw failure;
        }
    }

    @FunctionalInterface
    private interface Configuration {
        void accept(DebuggerSession session) throws Exception;
    }

    private static final class Workspace implements AutoCloseable {
        final AtomicInteger breakpointChanges = new AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<net.emustudio.emulib.plugin.compiler.SourceCodePosition> sourcePosition = new java.util.concurrent.atomic.AtomicReference<>();
        DebuggerTestMachine machine;
        DebuggerSession session;
        DebuggerPanel panel;
        DebugTableImpl table;

        @Override
        public void close() throws Exception {
            if (panel != null) SwingUtilities.invokeAndWait(panel::close);
            if (session != null) {
                machine.execution.close();
                session.close();
            }
        }
    }
}
