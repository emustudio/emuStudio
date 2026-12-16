/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui.table;

import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.plugins.memory.bytemem.RangeTree;
import net.emustudio.plugins.memory.bytemem.TestMemoryContextFactory;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class MemoryTableTest {
    private final MemoryAnnotations metadata = new MemoryAnnotations();
    private final CPUContext execution = new AbstractCPUContext() {
        @Override
        public String getName() {
            return "Test CPU";
        }

        @Override
        public boolean isPassedCyclesSupported() {
            return false;
        }

        @Override
        public int getInstructionLocation() {
            return 3;
        }
    };
    private MemoryTableModel tableModel;

    @Before
    public void setUp() {
        tableModel = new MemoryTableModel(TestMemoryContextFactory.create(65536, 2, 4));
        metadata.put(new MemoryAnnotations.Entry(1, 1, 1, 2, "label", "<start>", null));
        metadata.put(new MemoryAnnotations.Entry(Long.MIN_VALUE, 2, 2, 4, "CODE", "Label & details", null));
        metadata.put(new MemoryAnnotations.Entry(Long.MIN_VALUE, 3, 4, 6, "DATA", "buffer", null));
    }

    @Test(expected = NullPointerException.class)
    public void testConstructorNullTableModelThrows() {
        new MemoryTable(null, new JScrollPane(), metadata, execution);
    }

    @Test
    public void testGetTableModel() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), metadata, execution);
        assertSame(tableModel, table.getTableModel());
    }

    @Test
    public void testTableHasCorrectColumnCount() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), metadata, execution);
        assertEquals(16, table.getColumnCount());
    }

    @Test
    public void testTableHasCorrectRowCount() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), metadata, execution);
        assertEquals(16, table.getRowCount());
    }

    @Test
    public void testCellSelectionEnabled() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), metadata, execution);
        assertTrue(table.getCellSelectionEnabled());
    }

    @Test
    public void testSelectionModeIsSingle() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), metadata, execution);
        assertEquals(ListSelectionModel.SINGLE_SELECTION, table.getSelectionModel().getSelectionMode());
    }

    @Test
    public void testTableIsOpaque() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), metadata, execution);
        assertTrue(table.isOpaque());
    }

    @Test
    public void metadataColorsAndTooltipsFollowEachAddress() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), metadata, execution);
        tableModel.setCurrentBank(1);
        JLabel initial = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 1), 0, 1);
        assertFalse(initial.getToolTipText().contains("Label:"));
        tableModel.setCurrentBank(0);

        JLabel label = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 1), 0, 1);
        assertEquals(new Color(230, 230, 230), label.getBackground());
        assertTrue(label.getToolTipText().contains("&lt;start&gt;"));
        JLabel annotation = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 2), 0, 2);
        assertEquals(new Color(230, 230, 230), annotation.getBackground());
        assertTrue(annotation.getToolTipText().contains("Label &amp; details"));
        JLabel instruction = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 3), 0, 3);
        assertEquals(new Color(255, 204, 204), instruction.getBackground());
        assertTrue(instruction.getToolTipText().contains("Current instruction"));
        assertTrue(instruction.getToolTipText().contains("Label &amp; details"));
        JLabel dataStart = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 4), 0, 4);
        assertTrue(dataStart.getToolTipText().contains("Label: buffer"));
        assertFalse(dataStart.getToolTipText().contains("Label &amp; details"));
        JLabel dataEnd = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 5), 0, 5);
        assertEquals(new Color(230, 230, 230), dataEnd.getBackground());
        assertTrue(dataEnd.getToolTipText().contains("Label: buffer"));
        JLabel empty = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 6), 0, 6);
        assertNull(empty.getToolTipText());
    }

    @Test
    public void rendererFollowsThemeAndKeepsMemoryHighlightsDistinct() {
        var memory = TestMemoryContextFactory.create(65536, 2, 4);
        memory.setReadOnly(new RangeTree.Range(7, 7));
        MemoryTable table = new MemoryTable(new MemoryTableModel(memory), new JScrollPane(), metadata, execution);
        Object previous = UIManager.get("laf.dark");
        try {
            UIManager.put("laf.dark", true);
            table.setBackground(new Color(0x3c3f41));
            table.setForeground(new Color(0xbbbbbb));
            table.setSelectionBackground(new Color(0x264f78));
            table.setSelectionForeground(Color.WHITE);

            JLabel normal = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 6), 0, 6);
            assertEquals(table.getBackground(), normal.getBackground());
            assertEquals(table.getForeground(), normal.getForeground());

            Set<Color> highlights = new HashSet<>();
            highlights.add(table.getBackground());
            for (int column : new int[]{0, 1, 3, 7}) {
                JLabel cell = (JLabel) table.prepareRenderer(table.getCellRenderer(0, column), 0, column);
                Color background = cell.getBackground();
                assertTrue(highlights.add(background));
                assertTrue(Math.max(background.getRed(), Math.max(background.getGreen(), background.getBlue())) < 128);
                assertEquals(table.getForeground(), cell.getForeground());
            }

            table.changeSelection(0, 3, false, false);
            JLabel selection = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 3), 0, 3);
            assertEquals(table.getSelectionBackground(), selection.getBackground());
            assertEquals(table.getSelectionForeground(), selection.getForeground());
        } finally {
            UIManager.put("laf.dark", previous);
        }
    }

    @Test
    public void unavailableMetadataLeavesMemoryUsable() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), null, null);

        JLabel cell = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 1), 0, 1);

        assertEquals("00", cell.getText());
    }

    @Test
    public void rendererUsesCurrentLabels() {
        MemoryTable table = new MemoryTable(tableModel, new JScrollPane(), metadata, execution);
        metadata.replaceOwner(1, java.util.List.of(
                new MemoryAnnotations.Entry(1, 3, 1, 2, "label", "new label", null)));

        JLabel label = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 1), 0, 1);

        assertTrue(label.getToolTipText().contains("new label"));
        assertFalse(label.getToolTipText().contains("start"));
    }
}
