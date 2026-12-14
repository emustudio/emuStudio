/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem.gui.table;

import net.emustudio.plugins.memory.ssem.MemoryContextImpl;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;

import static org.junit.Assert.*;

public class MemoryCellRendererTest {

    private JScrollPane scrollPane;
    private MemoryCellRenderer renderer;
    private JTable table;

    @Before
    public void setUp() {
        MemoryContextImpl context = new MemoryContextImpl();
        MemoryTableModel tableModel = new MemoryTableModel(context);
        scrollPane = new JScrollPane();
        table = new JTable(tableModel);
        renderer = new MemoryCellRenderer(table.getTableHeader(), tableModel, scrollPane, table.getRowHeight());
    }

    @Test
    public void testRendererIsOpaque() {
        assertTrue(renderer.isOpaque());
    }

    @Test
    public void testRendererIsDoubleBuffered() {
        assertTrue(renderer.isDoubleBuffered());
    }

    @Test
    public void testGetRendererComponentForSelectedCell() {
        Component comp = renderer.getTableCellRendererComponent(table, "1", true, false, 0, 0);
        assertNotNull(comp);
        assertSame(renderer, comp);
        assertEquals("1", renderer.getText());
    }

    @Test
    public void testGetRendererComponentForUnselectedEvenRow() {
        Component comp = renderer.getTableCellRendererComponent(table, "0", false, false, 0, 6);
        assertNotNull(comp);
        assertEquals("0", renderer.getText());
        assertEquals(table.getBackground(), renderer.getBackground());
    }

    @Test
    public void testGetRendererComponentForUnselectedOddRow() {
        String key = "emuStudio.ssemAlternateRowBackground";
        Object previous = UIManager.get(key);
        try {
            UIManager.put(key, Color.GRAY);
            renderer.getTableCellRendererComponent(table, "0", false, false, 1, 6);
            assertEquals(Color.GRAY, renderer.getBackground());
        } finally {
            UIManager.put(key, previous);
        }
    }

    @Test
    public void testGetRendererComponentForLineColumn() {
        String key = "emuStudio.ssemLineBackground";
        Object previous = UIManager.get(key);
        try {
            UIManager.put(key, Color.PINK);
            renderer.getTableCellRendererComponent(table, "1", false, false, 0, 2);
            assertEquals(Color.PINK, renderer.getBackground());
            assertTrue(renderer.getFont().isBold());
        } finally {
            UIManager.put(key, previous);
        }
    }

    @Test
    public void testGetRendererComponentForInstructionColumn() {
        // Columns 13-15 are "instruction" columns
        Component comp = renderer.getTableCellRendererComponent(table, "1", false, false, 0, 14);
        assertNotNull(comp);
        assertEquals(table.getForeground(), renderer.getForeground());
        assertTrue(renderer.getFont().isBold());
    }

    @Test
    public void testGetRendererComponentForUnimportantColumn() {
        // Columns 5-12 and 16-31 are unimportant
        Component comp = renderer.getTableCellRendererComponent(table, "0", false, false, 0, 10);
        assertNotNull(comp);
        assertEquals(table.getForeground(), renderer.getForeground());
        assertFalse(renderer.getFont().isBold());
    }

    @Test
    public void selectedCellsUseTheCurrentTableColors() {
        renderer.getTableCellRendererComponent(table, "1", true, false, 0, 14);
        table.setSelectionBackground(Color.BLUE);
        table.setSelectionForeground(Color.YELLOW);

        renderer.getTableCellRendererComponent(table, "0", true, false, 0, 10);

        assertEquals(Color.BLUE, renderer.getBackground());
        assertEquals(Color.YELLOW, renderer.getForeground());
        assertFalse(renderer.getFont().isBold());
    }

    @Test
    public void testGetRendererComponentForHexColumn() {
        Component comp = renderer.getTableCellRendererComponent(table, "0xFF", false, false, 0, MemoryTableModel.COLUMN_HEX_VALUE);
        assertNotNull(comp);
        assertEquals("0xFF", renderer.getText());
    }

    @Test
    public void testScrollPaneHasRowHeader() {
        // The renderer constructor sets up the row header
        assertNotNull(scrollPane.getRowHeader());
    }
}

