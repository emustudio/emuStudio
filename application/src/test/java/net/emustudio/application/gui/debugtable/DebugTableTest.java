/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.flow.ExecutedJumps;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.StepObservers;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Color;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static net.emustudio.application.virtualcomputer.TestPlugins.apiFactory;
import static net.emustudio.application.virtualcomputer.TestPlugins.computer;
import static net.emustudio.emulib.application.annotations.Annotations.Kind.COMMENT;
import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;

public class DebugTableTest {
    private static final byte JUMP = (byte) 0xC3; // jmp nn
    private static final int ROWS = 11;
    private static final int MIDDLE = ROWS / 2;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final EmulationController controller = new EmulationController();
    private final AnnotationStore annotations = new AnnotationStore();
    private final DebuggingImpl debugging = new DebuggingImpl(annotations);
    private final List<SourceCodePosition> shown = new CopyOnWriteArrayList<>();
    private VirtualComputer computer;
    private CPUContext cpuContext;
    private MemoryContext<Byte> memory;
    private DebugTableModel model;
    private DebugTable table;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() throws Exception {
        computer = VirtualComputer.create(
                computer(folder.getRoot().toPath()), apiFactory(controller, annotations, debugging), RunMode.GUI
        );
        computer.initialize();
        CPU cpu = computer.getCPU().orElseThrow();
        cpuContext = computer.findContext(cpu, CPUContext.class).orElseThrow();
        debugging.attach(cpu, cpuContext);
        debugging.finishInitialization();
        memory = computer.findContext(computer.getMemory().orElseThrow(), MemoryContext.class)
                .orElseThrow();
        memory.write(0, new Byte[]{JUMP, 4, 0});
        memory.write(4, new Byte[]{JUMP, 100, 0});
        controller.attach(cpu, computer.getMemory().orElseThrow(), computer.getDevices());
        controller.reset().toCompletableFuture().get(5, TimeUnit.SECONDS);

        SwingUtilities.invokeAndWait(() -> {
            ExecutedJumps jumps = new ExecutedJumps(
                    new StepObservers(cpu), cpuContext.getDecoder(), cpu::getAddressSpaceSize
            );
            jumps.observe();
            model = new DebugTableModel(
                    cpu, cpuContext, memory, debugging.getDebugColumns(), annotations, new AnnotationOwners(computer)
            );
            table = new DebugTable(model, jumps);
            AnnotationMenu.install(table, model, annotations, mock(AnnotationEditor.class), true, shown::add);
            table.setSize(1000, ROWS * table.getRowHeight());
            table.doLayout();
            model.setMaxRows(ROWS);
        });
    }

    @After
    public void tearDown() {
        controller.close();
        computer.close();
    }

    @Test
    public void testClickOnArrowShowsItsOtherEndAndCpuStays() throws Exception {
        step();
        step();
        assertEquals(100, cpuContext.getInstructionLocation());

        SwingUtilities.invokeAndWait(() -> {
            model.showLocation(4);
            paint();
            assertEquals(4, model.getLocationAt(MIDDLE));
            click(findArrow(100), 1);
            assertEquals(100, model.getLocationAt(MIDDLE));

            paint();
            click(findArrow(4), 1);
            assertEquals(4, model.getLocationAt(MIDDLE));
        });
        assertEquals(100, cpuContext.getInstructionLocation());
    }

    @Test
    public void testSelectionStaysAtItsAddressOnOtherPages() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            model.showLocation(100);
            int instruction = table.convertColumnIndexToView(1);
            Point point = center(MIDDLE + 1, instruction);
            table.changeSelection(table.rowAtPoint(point), instruction, false, false);
            int selected = model.getLocationAt(MIDDLE + 1);
            assertEquals(selected, table.getSelectedLocation());

            model.showLocation(selected);

            assertEquals(selected, table.getSelectedLocation());
            assertTrue(table.isCellSelected(MIDDLE, instruction));
            assertFalse(table.isCellSelected(MIDDLE + 1, instruction));
        });
    }

    @Test
    public void testOverlappingAnnotationsMixTheirColors() throws Exception {
        annotations.add(Annotation.ofUser(100, 103, COMMENT, "red"), Color.RED);
        annotations.add(Annotation.ofUser(101, 104, COMMENT, "blue"), Color.BLUE);
        annotations.forPlugin(1).add(99, 100, COMMENT, "of a plugin");

        SwingUtilities.invokeAndWait(() -> {
            model.showLocation(101);
            Color none = table.getRowBackground(MIDDLE - 2);
            Color red = table.getRowBackground(MIDDLE - 1);
            Color both = table.getRowBackground(MIDDLE);
            Color blue = table.getRowBackground(MIDDLE + 2);

            assertEquals(table.getBackground(), none);
            assertTrue(red.getRed() > red.getBlue());
            assertTrue(blue.getBlue() > blue.getRed());
            assertEquals(both.getRed(), both.getBlue());
            assertTrue(both.getRed() > both.getGreen());

            UIManager.put("Table.selectionInactiveBackground", Color.LIGHT_GRAY); // FlatLaf defines it
            try {
                table.selectLocation(100);
                Color selected = table.getRowBackground(MIDDLE - 1);
                assertTrue(selected.getRed() > selected.getBlue());
            } finally {
                UIManager.put("Table.selectionInactiveBackground", null);
            }
        });
    }

    @Test
    public void testDoubleClickOnInstructionShowsItsSource() throws Exception {
        SourceCodePosition position = new SourceCodePosition(Path.of("program.asm"), 7, 1);
        annotations.forPlugin(1).add(0, 3, Annotations.Kind.SOURCE, "", position);

        SwingUtilities.invokeAndWait(() -> {
            int instruction = table.convertColumnIndexToView(1);
            click(center(MIDDLE, instruction), 1);
            click(center(MIDDLE + 1, instruction), 2);
            click(center(MIDDLE, table.convertColumnIndexToView(model.getFlowColumn())), 2);
            click(center(MIDDLE, 0), 2);
            assertEquals(List.of(), shown);

            click(center(MIDDLE, instruction), 2);
        });

        assertEquals(List.of(position), shown);
    }

    @Test
    public void testRepeatsAreExpandedByMarkerAndKeys() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            model.setFolding(true);
            model.showLocation(4);
            assertEquals(65536 - 7, model.getRepeats(MIDDLE + 1));
            Rectangle address = table.getCellRect(MIDDLE + 1, table.convertColumnIndexToView(model.getMarkerColumn()), true);
            Point marker = new Point(address.x + 5, address.y + 5);

            click(new Point((int) address.getMaxX() - 2, marker.y), 1);
            assertTrue(model.isFolded(MIDDLE + 1));
            click(marker, 1);
            assertTrue(model.isExpanded(MIDDLE + 1));
            assertEquals(8, model.getLocationAt(MIDDLE + 2));

            table.selectLocation(9);
            press("LEFT");
            assertTrue(model.isFolded(MIDDLE + 1));
            assertTrue(table.isCellSelected(MIDDLE + 1, 0));
            press("RIGHT");
            assertFalse(model.isFolded(MIDDLE + 1));
        });
    }

    @Test
    public void testArrowPointsToRowWhereItsTargetIsFolded() throws Exception {
        step();
        step();
        step();
        SwingUtilities.invokeAndWait(() -> {
            model.setFolding(true);
            model.showLocation(4);
            paint();
            assertTrue(model.isShownAt(MIDDLE + 1, 100));
            Rectangle cell = table.getCellRect(
                    MIDDLE + 1, table.convertColumnIndexToView(model.getFlowColumn()), true
            );
            String expected = "Jump from " + model.formatAddress(4) + " to " + model.formatAddress(100);
            assertTrue(IntStream.range(cell.x, cell.x + cell.width).anyMatch(x -> IntStream.range(
                    cell.y, cell.y + cell.height
            ).anyMatch(y -> expected.equals(table.getToolTipText(event(new Point(x, y), 0))))));
        });
    }

    private void press(String key) {
        Object action = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke(key));
        table.getActionMap().get(action).actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, key));
    }

    private void step() throws Exception {
        controller.step().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    private void paint() {
        table.paint(new BufferedImage(table.getWidth(), table.getHeight(), BufferedImage.TYPE_INT_RGB).getGraphics());
    }

    private Point findArrow(int address) {
        Rectangle cell = table.getCellRect(MIDDLE, table.convertColumnIndexToView(model.getFlowColumn()), true);
        for (int y = cell.y; y < cell.y + cell.height; y++) {
            for (int x = cell.x; x < cell.x + cell.width; x++) {
                String text = table.getToolTipText(event(new Point(x, y), 0));
                if (text != null && text.contains("Click") && text.contains(model.formatAddress(address))) {
                    return new Point(x, y);
                }
            }
        }
        throw new AssertionError("No arrow with address " + address);
    }

    private Point center(int row, int column) {
        Rectangle cell = table.getCellRect(row, column, true);
        return new Point((int) cell.getCenterX(), (int) cell.getCenterY());
    }

    private void click(Point point, int count) {
        table.dispatchEvent(event(point, count));
    }

    private MouseEvent event(Point point, int count) {
        return new MouseEvent(
                table, MouseEvent.MOUSE_CLICKED, 0, 0, point.x, point.y, count, false, MouseEvent.BUTTON1
        );
    }
}
