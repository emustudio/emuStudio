/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.TestCpu;
import net.emustudio.application.emulation.debugger.UserAnnotations;
import net.emustudio.application.gui.LogCapture;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.debugger.DebuggerColumn;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static net.emustudio.application.gui.debugger.DebuggerWorkspace.*;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class DebuggerPanelTest {
    private static final Color CURRENT_POSITION_BACKGROUND = new Color(0xffb3b3);
    private static final String PC_TOOLTIP = "Current instruction (PC)";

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

    @Test
    public void runningHidesFoldedRowsBeforeTheQueuedUiUpdate() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(16, observedSequence(12))) {
            onEdt(() -> {
                DebugTableModel model = workspace.model();
                workspace.panel.navigate(0);
                model.setFoldRepeats(true);
                int foldedRow = model.rowForAddress(1);
                assertTrue(model.isFolded(foldedRow));

                workspace.machine.state(CPU.RunState.STATE_RUNNING);

                assertNull(model.getValueAt(foldedRow, 2));
                assertFalse(model.isFolded(foldedRow));
            });

            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);

            onEdt(() -> assertTrue(workspace.model().isFolded(workspace.model().rowForAddress(1))));
        }
    }

    @Test
    public void foldedListingSelectionKeepsSummaryAndDisablesAmbiguousPopupActions() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(16, observedSequence(12))) {
            onEdt(() -> {
                DebugTableModel model = workspace.model();
                DebugTableImpl table = workspace.table;
                model.setMaxRows(7);
                workspace.panel.navigate(0);
                model.setFoldRepeats(true);
                table.getSelectionModel().addListSelectionListener(event -> {
                    if (!event.getValueIsAdjusting() && table.getSelectedRow() >= 0)
                        workspace.panel.followAddress(model.getLocationAt(table.getSelectedRow()));
                });
                int row = model.rowForAddress(6);

                table.setRowSelectionInterval(row, row);
                JPopupMenu popup = table.getComponentPopupMenu();
                showPopup(popup);

                assertTrue(model.isFolded(table.getSelectedRow()));
                assertEquals("NOP × 11", model.getValueAt(row, 2));
                assertFalse(component(popup, JMenuItem.class, "Go to source").isEnabled());
                assertFalse(component(popup, JMenuItem.class, "Set breakpoint").isEnabled());
                assertFalse(workspace.session.isBreakpointSet(1));

                workspace.panel.navigate(6);

                assertEquals(6, workspace.selectedAddress());
                assertFalse(model.isFolded(table.getSelectedRow()));

                table.clearSelection();
                model.refreshFolding();

                assertEquals(-1, table.getSelectedRow());
            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void flowArrowClicksFollowOutgoingAndIncomingAddressesWithoutMovingPc() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(8, session -> {
            observed(session, 0, OptionalInt.of(1));
            observed(session, 1, OptionalInt.of(3));
        })) {
            onEdt(() -> {
                DebugTableImpl table = workspace.table;
                table.setSize(table.getPreferredSize().width, 78);
                table.doLayout();
                workspace.panel.navigate(0);

                clickFlowEndpoint(table, 1);

                assertEquals(1, workspace.selectedAddress());

                clickFlowEndpoint(table, 0);

                assertEquals(0, workspace.selectedAddress());
                assertTrue(workspace.panel.isInstructionView());
                assertNull(workspace.sourcePosition.get());
            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void stepDoesNotRenderCellsForSizingOrResetUserColumnWidths() throws Exception {
        AtomicInteger pc = new AtomicInteger();
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(8, session -> {
            when(TestCpu.context(session.cpu).getInstructionLocation()).thenAnswer(call -> pc.get());
            when(session.cpu.step()).thenAnswer(call -> {
                pc.incrementAndGet();
                return CPU.RunState.STATE_STOPPED_BREAK;
            });
        })) {
            AtomicInteger rendered = new AtomicInteger();
            AtomicInteger updates = new AtomicInteger();
            onEdt(() -> {
                flushUiEvents();
                workspace.model().addTableModelListener(event -> updates.incrementAndGet());
                workspace.table.setDefaultRenderer(String.class, new DefaultTableCellRenderer() {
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

            onEdt(() -> {
                flushUiEvents();
                assertEquals("Steps must not measure table cells", 0, rendered.get());
                assertEquals("One table update per completed step", 1, updates.get());
                assertEquals(350, workspace.table.getColumnModel().getColumn(2).getPreferredWidth());
                assertTrue(workspace.model().isRowAtCurrentInstruction(1));
                assertEquals(-1, workspace.table.getSelectedRow());
            });
        }
    }

    @Test
    public void defaultInstructionSelectionStaysEmptyThroughTabsRefreshAndStepping() throws Exception {
        AtomicInteger pc = new AtomicInteger();
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(8, session ->
                when(TestCpu.context(session.cpu).getInstructionLocation()).thenAnswer(call -> pc.get()))) {
            onEdt(() -> {
                DebugTableImpl table = workspace.table;
                assertEquals(-1, table.getSelectedRow());
                assertTrue(workspace.model().isRowAtCurrentInstruction(1));

                workspace.tab("Debugger");
                workspace.panel.showInstructions();
                assertEquals(-1, table.getSelectedRow());

                workspace.model().setMaxRows(5);
                assertEquals(-1, table.getSelectedRow());

                pc.set(2);
                workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            });

            onEdt(() -> {
                DebugTableImpl table = workspace.table;
                assertEquals(-1, table.getSelectedRow());
                assertTrue(workspace.model().isRowAtCurrentInstruction(2));

                workspace.panel.navigate(3);
                assertEquals(3, workspace.selectedAddress());

                table.clearSelection();
                workspace.model().memoryChanged(0, 0);
                assertEquals(-1, table.getSelectedRow());

                pc.set(4);
                workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            });

            onEdt(() -> {
                assertEquals(-1, workspace.table.getSelectedRow());
                assertTrue(workspace.model().isRowAtCurrentInstruction(2));
            });
        }
    }

    @Test
    public void instructionPopupTogglesBreakpointAtRightClickedAddress() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(8)) {
            onEdt(() -> {
                DebugTableImpl table = workspace.table;
                table.setRowSelectionInterval(0, 0);
                int address = workspace.model().getLocationAt(2);
                Rectangle cell = table.getCellRect(2, 0, true);
                MouseEvent press = new MouseEvent(table, MouseEvent.MOUSE_PRESSED, 0, 0,
                        cell.x + 1, cell.y + 1, 1, false, MouseEvent.BUTTON3);
                for (MouseListener listener : table.getMouseListeners()) listener.mousePressed(press);
                JPopupMenu popup = table.getComponentPopupMenu();
                showPopup(popup);
                JMenuItem toggle = component(popup, JMenuItem.class, "Set breakpoint");

                toggle.doClick(0);
                flushUiEvents();
                showPopup(popup);

                assertTrue(workspace.session.isBreakpointSet(address));
                assertFalse(workspace.session.isBreakpointSet(0));
                assertEquals(1, workspace.breakpointChanges.get());
                assertTrue(workspace.panel.isInstructionView());
                assertEquals("Unset breakpoint", toggle.getText());

                toggle.doClick(0);
                flushUiEvents();
                showPopup(popup);

                assertFalse(workspace.session.isBreakpointSet(address));
                assertEquals(2, workspace.breakpointChanges.get());
                assertEquals("Set breakpoint", toggle.getText());
            });
        }
    }

    @Test
    public void instructionPopupDisablesBreakpointWithoutSelectionOrWhileRunning() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(2)) {
            onEdt(() -> {
                workspace.table.clearSelection();
                JPopupMenu popup = workspace.table.getComponentPopupMenu();

                showPopup(popup);

                assertFalse(component(popup, JMenuItem.class, "Set breakpoint").isEnabled());
                workspace.table.setRowSelectionInterval(0, 0);
            });

            workspace.machine.state(CPU.RunState.STATE_RUNNING);

            onEdt(() -> {
                JPopupMenu popup = workspace.table.getComponentPopupMenu();
                JMenuItem toggle = component(popup, JMenuItem.class, "Set breakpoint");
                showPopup(popup);
                assertFalse(toggle.isEnabled());

                toggle.doClick(0);
                flushUiEvents();

                assertEquals(0, workspace.breakpointChanges.get());
            });
        }
    }

    @Test
    public void browsingAnAddressSelectsItWithoutMovingCpuAndRejectsAddressesOutsideMemory() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(3)) {
            List<Integer> selections = new ArrayList<>();
            onEdt(() -> {
                workspace.panel.setAddressSelectionListener(selections::add);

                workspace.panel.navigate(1);

                assertTrue(workspace.panel.isInstructionView());
                assertEquals("Instruction listing", workspace.table.getAccessibleContext().getAccessibleName());
                assertThrows(IllegalArgumentException.class, () -> workspace.panel.navigate(-1));
                assertThrows(IllegalArgumentException.class, () -> workspace.panel.navigate(3));
                assertTrue(workspace.panel.isInstructionView());
            });

            assertEquals(List.of(1), selections);
            verify(workspace.machine.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void executionDisablesTableWithoutHidingInstructionListing() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(2)) {
            AtomicReference<Icon> marker = new AtomicReference<>();
            onEdt(() -> {
                JLabel paused = addressCell(workspace, 0);
                marker.set(paused.getIcon());
                assertTrue(workspace.model().isRowAtCurrentInstruction(workspace.model().rowForAddress(0)));
                assertEquals(CURRENT_POSITION_BACKGROUND, paused.getBackground());
                assertEquals(PC_TOOLTIP, paused.getToolTipText());
            });

            workspace.machine.state(CPU.RunState.STATE_RUNNING);

            onEdt(() -> {
                JLabel running = addressCell(workspace, 0);
                assertFalse(workspace.model().isRowAtCurrentInstruction(workspace.model().rowForAddress(0)));
                assertNotSame(marker.get(), running.getIcon());
                assertNotEquals(CURRENT_POSITION_BACKGROUND, running.getBackground());
                assertNull(running.getToolTipText());
                assertFalse(workspace.table.isEnabled());
                assertTrue(workspace.table.isVisible());
            });

            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);

            onEdt(() -> {
                JLabel resumed = addressCell(workspace, 0);
                assertTrue(workspace.model().isRowAtCurrentInstruction(workspace.model().rowForAddress(0)));
                assertSame(marker.get(), resumed.getIcon());
                assertEquals(CURRENT_POSITION_BACKGROUND, resumed.getBackground());
                assertEquals(PC_TOOLTIP, resumed.getToolTipText());

                workspace.panel.showInstructions();

                assertTrue(workspace.table.isVisible());
                assertTrue(workspace.table.isEnabled());
            });
        }
    }

    @Test
    public void instructionRowsShowLabelFirstBreakpointsAsBoldTextAndCustomColumnsFromTheModel() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(2, session ->
                session.annotations().add(new UserAnnotations.Entry(0, "start", "CODE")))) {
            onEdt(() -> {
                DebugTableImpl table = workspace.table;
                assertEquals(List.of("label", "address", "instruction", "opcode", "flow"), columnNames(table));
                assertEquals(table.getColumnCount(), table.getModel().getColumnCount());
                assertEquals("", table.getValueAt(0, 0));
                for (int column = 0; column < table.getColumnCount(); column++) {
                    assertTrue(table.getColumnModel().getColumn(column).getMinWidth()
                            < table.getColumnModel().getColumn(column).getPreferredWidth());
                }
                assertEquals(JTable.AUTO_RESIZE_OFF, table.getAutoResizeMode());
                assertEquals("start", tooltipAt(table, 1));

                assertTrue(applyBreakpoint(workspace, BreakpointDialog.Operation.SET, 0));

                assertTrue(rendered(table, 1, 0).getFont().isBold());

                workspace.model().setDebuggerColumns(List.of(DebuggerColumn.text("renamed", address -> "custom")));

                assertSame(workspace.model(), table.getModel());
                assertEquals("label", table.getColumnName(0));
                assertEquals("renamed", table.getColumnName(1));
            });
        }
    }

    @Test
    public void instructionRowsAndTooltipsCoverAnnotationRangeWithStableColors() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(3, session -> {
            session.annotations().add(new UserAnnotations.Entry(-1, 0, 2, "range", "CODE"));
            session.annotations().add(new UserAnnotations.Entry(-1, 1, 2, "inner", "CODE"));
        })) {
            onEdt(() -> {
                DebugTableImpl table = workspace.table;
                workspace.model().setMaxRows(7);
                Color rangeTint = annotationTint(0, 2, table.getBackground());

                assertEquals("range", tooltipAt(table, 3));
                assertEquals(rangeTint, table.createToolTip().getBackground());

                assertEquals("range | inner", tooltipAt(table, 4));
                Color overlap = table.createToolTip().getBackground();
                assertNotEquals(rangeTint, overlap);

                table.clearSelection();

                for (int column = 0; column < table.getColumnCount(); column++) {
                    assertEquals(overlap, rendered(table, 4, column).getBackground());
                    assertEquals(table.getBackground(), rendered(table, 5, column).getBackground());
                    assertEquals(table.getBackground(), rendered(table, 0, column).getBackground());
                }

                table.setRowSelectionInterval(4, 4);

                assertEquals(table.getSelectionBackground(), rendered(table, 4, 0).getBackground());
                assertEquals(CURRENT_POSITION_BACKGROUND, rendered(table, 3, 0).getBackground());
                assertNull(tooltipAt(table, 5));
                assertNull(tooltipAt(table, 0));
            });
        }
    }

    @Test
    public void breakpointRequestsEditOnlyTheBreakpointAndLogAddressesOutsideCpu() throws Exception {
        try (LogCapture logs = new LogCapture(DebuggerPanel.class);
             DebuggerWorkspace workspace = DebuggerWorkspace.open(2)) {
            onEdt(() -> {
                assertTrue(applyBreakpoint(workspace, BreakpointDialog.Operation.SET, 1));

                assertTrue(workspace.session.isBreakpointSet(1));
                assertTrue(workspace.panel.isInstructionView());
                assertEquals(1, workspace.breakpointChanges.get());

                assertTrue(applyBreakpoint(workspace, BreakpointDialog.Operation.UNSET, 1));

                assertFalse(workspace.session.isBreakpointSet(1));
                assertEquals(2, workspace.breakpointChanges.get());

                assertFalse(applyBreakpoint(workspace, BreakpointDialog.Operation.SET, 2));
            });

            assertTrue(workspace.session.config.getBreakpoints().isEmpty());
            assertEquals(2, workspace.breakpointChanges.get());
            assertTrue(logs.contains("Address outside CPU"));
        }
    }

    @Test
    public void closingPanelHidesListingAndDetachesItsListenerWhileSessionRemainsUsable() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(1)) {
            onEdt(() -> {
                workspace.panel.close();
                workspace.panel.close();

                assertNull(workspace.model().getValueAt(workspace.model().rowForAddress(0), 2));
            });
            clearInvocations(workspace.machine.debug);

            workspace.machine.execution.step().join();
            onEdt(() -> {});

            verify(workspace.machine.debug, never()).compile(anyString());
            workspace.session.requirePaused();
        }
    }

    @Test
    public void breakpointHitsSelectTheNextPcWithoutConsultingMemory() throws Exception {
        AtomicInteger pc = new AtomicInteger(1);
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4, session -> {
            session.annotations().add(new UserAnnotations.Entry(1, "entry", "CODE"));
            when(TestCpu.context(session.cpu).getInstructionLocation()).thenAnswer(call -> pc.get());
            session.setBreakpoint(1, true);
            clearInvocations(session.memory);
        })) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            onEdt(() -> {
                assertTrue(workspace.session.beforeStep());
                workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
            });

            onEdt(() -> {
                assertTrue(workspace.panel.isInstructionView());
                assertEquals(1, workspace.selectedAddress());
                assertEquals("entry", workspace.annotationResults().getModel().getElementAt(0).text);
            });

            pc.set(3);
            stopOnEdt(workspace);

            onEdt(() -> assertEquals(3, workspace.selectedAddress()));

            stopOnEdt(workspace);

            onEdt(() -> assertEquals(3, workspace.selectedAddress()));
            verify(workspace.machine.memory, never()).getCellTypeClass();
            verify(workspace.machine.memory, never()).getSize();
        }
    }

    @Test
    public void goToSourcePopupUsesSelectedInstruction() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(3)) {
            SourceCodePosition position = mock(SourceCodePosition.class);
            workspace.session.annotationEngine.put(new MemoryAnnotations.Entry(1, 0, 1, 2, "source", "", position));

            onEdt(() -> {
                workspace.panel.navigate(1);
                component(workspace.table.getComponentPopupMenu(), JMenuItem.class, "Go to source").doClick(0);
            });

            assertSame(position, workspace.sourcePosition.get());
        }
    }

    private static DebuggerWorkspace.Setup observedSequence(int count) {
        return session -> {
            for (int at = 0; at < count; at++) observed(session, at, OptionalInt.of(at + 1));
        };
    }

    private static void stopOnEdt(DebuggerWorkspace workspace) throws Exception {
        onEdt(() -> workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK));
    }

    private static boolean applyBreakpoint(DebuggerWorkspace workspace, BreakpointDialog.Operation operation,
                                           int address) {
        boolean applied = workspace.panel.applyBreakpointRequest(new BreakpointDialog.Request(operation, address));
        flushUiEvents();
        return applied;
    }

    private static void clickFlowEndpoint(DebugTableImpl table, int address) {
        int row = table.instructionModel().rowForAddress(address);
        assertTrue("Missing flow endpoint " + address, row >= 0);
        int column = table.convertColumnIndexToView(table.instructionModel().flowColumnIndex());
        Rectangle cell = table.getCellRect(row, column, true);
        for (int type : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            table.dispatchEvent(new MouseEvent(table, type, System.currentTimeMillis(), 0,
                    cell.x + 11, (int) cell.getCenterY(), 1, false, MouseEvent.BUTTON1));
        }
    }

    private static JLabel addressCell(DebuggerWorkspace workspace, int address) {
        int row = workspace.model().rowForAddress(address);
        int column = workspace.table.getColumnModel().getColumnIndex("address");
        return (JLabel) rendered(workspace.table, row, column);
    }

    private static Component rendered(JTable table, int row, int column) {
        return table.prepareRenderer(table.getCellRenderer(row, column), row, column);
    }

    private static String tooltipAt(JTable table, int row) {
        Rectangle cell = table.getCellRect(row, 0, true);
        return table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0,
                cell.x + 1, cell.y + 1, 0, false));
    }

    private static List<String> columnNames(JTable table) {
        List<String> names = new ArrayList<>();
        for (int column = 0; column < table.getColumnCount(); column++) names.add(table.getColumnName(column));
        return names;
    }

    /**
     * The stable color contract for an annotation range: a hue picked from its bounds, tinted 28/255 over the
     * table background. Spelled out here because the background depends on the look and feel.
     */
    private static Color annotationTint(int start, int end, Color background) {
        Color lane = Color.getHSBColor(Math.floorMod((start * 31 + end) * 0x9E3779B9, 360) / 360f, .55f, .78f);
        return new Color(tint(lane.getRed(), background.getRed()), tint(lane.getGreen(), background.getGreen()),
                tint(lane.getBlue(), background.getBlue()));
    }

    private static int tint(int lane, int background) {
        return (lane * 28 + background * 227 + 127) / 255;
    }
}
