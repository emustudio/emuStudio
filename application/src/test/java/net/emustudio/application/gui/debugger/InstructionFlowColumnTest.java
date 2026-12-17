/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.TestCpu;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.FlowAnalysis;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.debugger.DebuggerColumn;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.application.gui.debugger.DebuggerWorkspace.onEdt;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

public class InstructionFlowColumnTest {

    @Test
    public void foldedEndpointKeepsExactTargetAndSummaryShowsOnlyExternalEdges() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.executed(93, 94);
            for (int at = 94; at < 100; at++) fixture.executed(at, at + 1);
            AtomicInteger navigated = new AtomicInteger(-1);
            onEdt(() -> {
                fixture.table.setFlowNavigation(navigated::set);
                fixture.model.setFoldRepeats(true);
                fixture.select(100);
                int foldedRow = fixture.model.rowForAddress(99);
                Point endpoint = fixture.endpoint(99);

                fixture.click(endpoint, 1);

                assertTrue(fixture.model.isFolded(foldedRow));
                assertEquals(99, fixture.flow.targetAt(endpoint));
                assertFalse(fixture.flow.tooltipAt(endpoint).contains("not on this page"));
                assertEquals(99, navigated.get());

                fixture.table.setRowSelectionInterval(foldedRow, foldedRow);

                List<FlowAnalysis.Edge> edges = fixture.model.observedEdges(foldedRow);
                assertEquals(1, edges.size());
                assertEquals(99, edges.get(0).from);
                assertEquals(100, edges.get(0).to);
                assertTrue(fixture.paintedPixels() > 0);
            });
        }
    }

    @Test
    public void selfLoopRemainsVisibleAtFoldBoundary() throws Exception {
        try (Fixture fixture = new Fixture()) {
            for (int at = 94; at < 99; at++) fixture.executed(at, at + 1);
            fixture.executed(99, 99);
            onEdt(() -> {
                fixture.model.setFoldRepeats(true);
                int loopRow = fixture.model.rowForAddress(99);

                fixture.table.setRowSelectionInterval(loopRow, loopRow);

                assertFalse(fixture.model.isFolded(loopRow));
                assertTrue(fixture.model.isFolded(fixture.model.rowForAddress(98)));
                assertTrue(fixture.model.observedEdges(loopRow).stream().anyMatch(edge -> edge.from == 99 && edge.to == 99));
                assertTrue(fixture.paintedPixels() > 0);
            });
        }
    }

    @Test
    public void disclosureAndKeyboardToggleRunsWithoutSourceClickOrPcChange() throws Exception {
        try (Fixture fixture = new Fixture()) {
            for (int at = 100; at < 110; at++) fixture.executed(at, at + 1);
            AtomicInteger sourceClicks = fixture.countSourceClicks();
            onEdt(() -> {
                fixture.model.setFoldRepeats(true);
                int row = fixture.model.rowForAddress(101);
                assertTrue(fixture.model.isFolded(row));
                Rectangle addressCell = fixture.table.getCellRect(row, fixture.table.convertColumnIndexToView(1), true);

                fixture.click(new Point(addressCell.x + 7, (int) addressCell.getCenterY()), 1);

                assertFalse(fixture.model.isFolded(row));
                assertEquals(0, sourceClicks.get());

                fixture.table.setRowSelectionInterval(row, row);
                fixture.perform("collapseRepeats");

                assertTrue(fixture.model.isFolded(row));

                fixture.table.setRowSelectionInterval(row, row);
                fixture.perform("expandRepeats");

                assertFalse(fixture.model.isFolded(row));
                verify(fixture.cpu, never()).setInstructionLocation(anyInt());
            });
        }
    }

    @Test
    public void hiddenRunningValuesNeverDecodeDuringPaintingOrFoldGestures() throws Exception {
        try (Fixture fixture = new Fixture()) {
            AtomicBoolean visible = new AtomicBoolean(true);
            AtomicInteger decodes = new AtomicInteger();
            when(fixture.cpu.getDecoder()).thenReturn(at -> {
                decodes.incrementAndGet();
                return DecodedInstruction.of(at, 1, "NOP", "00");
            });
            for (int at = 90; at < 110; at++) fixture.executed(at, at + 1);
            onEdt(() -> {
                fixture.model.setPresentation(at -> "", visible::get, visible::get);
                fixture.model.setFoldRepeats(true);
                fixture.model.memoryChanged(0, 256);
                // The CPU starts running: values are hidden, the table is disabled and PC moves.
                visible.set(false);
                fixture.table.setEnabled(false);
                when(TestCpu.context(fixture.cpu).getInstructionLocation()).thenReturn(101);
                int prepared = decodes.get();

                fixture.table.paint(new BufferedImage(fixture.table.getWidth(), fixture.table.getHeight(),
                        BufferedImage.TYPE_INT_RGB).getGraphics());
                fixture.model.toggleFoldAt(3);
                fixture.model.refreshFolding();
                fixture.model.setFoldRepeats(false);

                assertTrue(fixture.model.isFoldRepeats());
                assertEquals(prepared, decodes.get());
            });
        }
    }

    @Test
    public void selectionShowsBothDirectionsAndSelfLoop() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.executed(99, 100);
            fixture.executed(100, 101);
            fixture.executed(100, 100);
            onEdt(() -> {
                assertEquals(0, fixture.paintedPixels());

                fixture.select(100);

                assertTrue(fixture.paintedPixels() > 0);
                assertEquals(99, fixture.flow.targetAt(fixture.endpoint(99)));
                assertEquals(101, fixture.flow.targetAt(fixture.endpoint(101)));
                assertTrue(fixture.flow.tooltipAt(fixture.endpoint(99)).contains("0063 → 0064"));
                assertTrue(fixture.flow.tooltipAt(fixture.endpoint(101)).contains("0064 → 0065"));

                fixture.table.clearSelection();

                assertEquals(0, fixture.paintedPixels());
            });
        }
    }

    @Test
    public void arrowGestureNavigatesOtherEndpointWithoutSelectingRowUnderPathOrOpeningSource() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.executed(99, 100);
            fixture.executed(100, 101);
            AtomicInteger target = new AtomicInteger(-1);
            AtomicInteger sourceClicks = fixture.countSourceClicks();
            onEdt(() -> {
                fixture.table.setFlowNavigation(target::set);
                fixture.select(100);

                fixture.click(fixture.endpoint(99), 2);

                assertEquals(99, target.get());
                assertEquals(100, fixture.selectedAddress());
                assertEquals(0, sourceClicks.get());

                fixture.click(fixture.endpoint(101), 1);

                assertEquals(101, target.get());
                assertEquals(100, fixture.selectedAddress());

                // Navigating moves the selection, so the old endpoint point now lies on another arrow.
                Point oldEndpoint = fixture.endpoint(101);
                fixture.table.setFlowNavigation(fixture::select);

                fixture.click(oldEndpoint, 1);
                fixture.click(oldEndpoint, 2);

                assertEquals(0, sourceClicks.get());
                verify(fixture.cpu, never()).setInstructionLocation(anyInt());
            });
        }
    }

    @Test
    public void offPageEndpointsKeepTooltipsAndClickableStubs() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.executed(2, 100);
            for (int address = 94; address < 100; address++) fixture.executed(address, address + 1);
            fixture.executed(100, 220);
            AtomicInteger target = new AtomicInteger(-1);
            onEdt(() -> {
                fixture.table.setFlowNavigation(target::set);
                fixture.select(100);
                Map<Integer, Point> stubs = fixture.offPageStubs();

                fixture.click(stubs.get(220), 1);

                assertEquals(Set.of(2, 220), stubs.keySet());
                assertTrue(fixture.flow.tooltipAt(stubs.get(2)).contains("Go to 0002"));
                assertTrue(fixture.flow.tooltipAt(stubs.get(220)).contains("Go to 00DC"));
                assertEquals(220, target.get());
            });
        }
    }

    @Test
    public void denseOffPageStubsRemainClickableAtMinimumWidthAfterResize() throws Exception {
        try (Fixture fixture = new Fixture()) {
            for (int source = 1; source <= 12; source++) fixture.executed(source, 100);
            for (int target = 200; target < 212; target++) fixture.executed(100, target);
            AtomicInteger navigated = new AtomicInteger(-1);
            onEdt(() -> {
                fixture.table.setFlowNavigation(navigated::set);
                fixture.table.setSize(fixture.table.getWidth(), 100);
                fixture.model.setMaxRows(3);
                fixture.select(100);
                int column = fixture.flowViewColumn();

                fixture.table.setSize(fixture.table.getWidth(), 78);
                fixture.table.dispatchEvent(new ComponentEvent(fixture.table, ComponentEvent.COMPONENT_RESIZED));
                fixture.table.getColumnModel().getColumn(column).setWidth(80);
                fixture.table.setSize(fixture.table.getColumnModel().getTotalColumnWidth(), 78);

                assertEquals(3, fixture.model.getRowCount());
                Map<Integer, Point> stubs = fixture.offPageStubs();
                for (int address = 1; address <= 11; address++) {
                    assertTrue("Missing incoming source " + address, stubs.containsKey(address));
                    fixture.click(stubs.get(address), 1);
                    assertEquals(address, navigated.get());
                }
                for (int address = 200; address < 212; address++) {
                    assertTrue("Missing outgoing target " + address, stubs.containsKey(address));
                    fixture.click(stubs.get(address), 1);
                    assertEquals(address, navigated.get());
                }
            });
        }
    }

    @Test
    public void geometryFollowsColumnMovesResizesAndHorizontalViewport() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.executed(100, 101);
            onEdt(() -> {
                fixture.select(100);

                fixture.table.moveColumn(fixture.flowViewColumn(), 0);
                fixture.table.getColumnModel().getColumn(0).setWidth(220);

                assertEquals(101, fixture.flow.targetAt(fixture.endpoint(101)));

                fixture.table.moveColumn(0, fixture.table.getColumnCount() - 1);
                JScrollPane scroll = new JScrollPane(fixture.table);
                scroll.setSize(240, 220);
                scroll.doLayout();
                fixture.table.setSize(fixture.table.getPreferredSize().width, 182);
                fixture.table.doLayout();
                scroll.getViewport().setViewPosition(new Point(450, 0));
                Point endpoint = fixture.endpoint(101);

                assertTrue(fixture.table.getVisibleRect().contains(endpoint));
                assertEquals(101, fixture.flow.targetAt(endpoint));

                scroll.getViewport().setViewPosition(new Point(0, 0));

                assertEquals(-1, fixture.flow.targetAt(endpoint));
            });
        }
    }

    @Test
    public void hiddenRunningValuesAndResetRemoveArrows() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.executed(100, 101);
            onEdt(() -> {
                fixture.select(100);

                fixture.table.setEnabled(false);

                assertEquals(0, fixture.paintedPixels());
                assertEquals(-1, fixture.flow.targetAt(fixture.endpoint(101)));

                fixture.table.setEnabled(true);
                fixture.model.setPresentation(at -> "", () -> false, () -> false);

                assertEquals(0, fixture.paintedPixels());

                fixture.model.setPresentation(at -> "", () -> true, () -> true);

                assertTrue(fixture.paintedPixels() > 0);

                fixture.session.flow.reset();

                assertEquals(0, fixture.paintedPixels());
            });
        }
    }

    @Test
    public void customCpuFlowTitleDoesNotStealApplicationColumnGeometry() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.executed(100, 101);
            onEdt(() -> {
                fixture.model.setDebuggerColumns(List.of(DebuggerColumn.text("Flow", at -> "CPU value")));
                fixture.table.setSize(fixture.table.getColumnModel().getTotalColumnWidth(), 182);

                fixture.select(100);

                assertEquals(2, fixture.flowViewColumn());
                assertEquals("CPU value", fixture.model.getValueAt(fixture.table.getSelectedRow(), 1));
                assertEquals(101, fixture.flow.targetAt(fixture.endpoint(101)));
            });
        }
    }

    /** Seven-row table at PC 100 over 256 bytes of one-byte NOPs, with the flow column installed. */
    private static final class Fixture implements AutoCloseable {
        final CPU cpu = TestCpu.mockCpu();
        final DebuggerSession session;
        final DebugTableModel model = new DebugTableModel();
        DebugTableImpl table;
        InstructionFlowColumn flow;

        Fixture() throws Exception {
            when(cpu.getAddressSpaceSize()).thenReturn(256);
            when(TestCpu.context(cpu).getInstructionLocation()).thenReturn(100);
            when(cpu.getDecoder()).thenReturn(at -> DecodedInstruction.of(at, 1, "NOP", "00"));
            session = new DebuggerSession(cpu, "Test CPU", TestCpu.context(cpu), null, null, new MemoryAnnotations());
            onEdt(() -> {
                model.setCPU(cpu, TestCpu.context(cpu));
                model.setDebuggerSession(session);
                table = new DebugTableImpl(model);
                table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
                table.setRowHeight(26);
                table.setSize(table.getPreferredSize().width, 182);
                table.doLayout();
                model.setMaxRows(7);
                flow = new InstructionFlowColumn(table, model);
            });
        }

        void executed(int address, int next) {
            session.afterStep(true, Optional.of(DecodedInstruction.of(address, 1, "NOP", "00")),
                    OptionalInt.of(next), Optional.empty());
        }

        int flowViewColumn() {
            return table.convertColumnIndexToView(model.flowColumnIndex());
        }

        void select(int address) {
            model.showAddress(address);
            int row = rowOnPage(address);
            table.setRowSelectionInterval(row, row);
        }

        int selectedAddress() {
            return model.getLocationAt(table.getSelectedRow());
        }

        Point endpoint(int address) {
            Rectangle cell = table.getCellRect(rowOnPage(address), flowViewColumn(), true);
            return new Point(cell.x + 11, (int) cell.getCenterY());
        }

        private int rowOnPage(int address) {
            int row = model.rowForAddress(address);
            if (row < 0) throw new AssertionError("Address not on page: " + address);
            return row;
        }

        /** Scans the top and bottom edges of the flow column for stubs leading to off-page addresses. */
        Map<Integer, Point> offPageStubs() {
            Rectangle column = table.getCellRect(0, flowViewColumn(), true);
            Map<Integer, Point> stubs = new HashMap<>();
            for (int y : new int[] {8, table.getHeight() - 8}) {
                for (int x = column.x; x < column.getMaxX(); x++) {
                    Point point = new Point(x, y);
                    String tooltip = flow.tooltipAt(point);
                    if (tooltip != null && tooltip.contains("not on this page")) stubs.putIfAbsent(flow.targetAt(point), point);
                }
            }
            return stubs;
        }

        AtomicInteger countSourceClicks() throws Exception {
            AtomicInteger clicks = new AtomicInteger();
            onEdt(() -> table.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent event) {
                    clicks.incrementAndGet();
                }
            }));
            return clicks;
        }

        void click(Point point, int count) {
            for (int type : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED})
                table.dispatchEvent(new MouseEvent(table, type, System.currentTimeMillis(), 0,
                        point.x, point.y, count, false, MouseEvent.BUTTON1));
        }

        void perform(String action) {
            table.getActionMap().get(action).actionPerformed(new ActionEvent(table, 0, ""));
        }

        int paintedPixels() {
            BufferedImage image = new BufferedImage(table.getWidth(), table.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            try {
                flow.paint(graphics);
            } finally {
                graphics.dispose();
            }
            int count = 0;
            for (int y = 0; y < image.getHeight(); y++)
                for (int x = 0; x < image.getWidth(); x++)
                    if ((image.getRGB(x, y) >>> 24) != 0) count++;
            return count;
        }

        @Override
        public void close() {
            session.close();
        }
    }
}
