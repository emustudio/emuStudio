/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.emulib.application.ui.debugger.DebuggerColumn;
import org.junit.Test;

import javax.swing.*;
import javax.swing.border.Border;
import java.awt.*;
import java.awt.image.BufferedImage;

import static net.emustudio.application.gui.framework.EmuStudioGui.FONT_MONOSPACED;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class TextCellRendererTest {
    private static final Color DARK = new Color(60, 63, 65);

    @Test
    public void currentRowAndBreakpointRemainDistinctWithSelection() {
        DebugTableModel model = addressModelWithPcAtRow0();
        when(model.getRowCount()).thenReturn(2);
        DebugTableImpl table = new DebugTableImpl(model);
        table.setBackground(new Color(70, 73, 75));
        table.setForeground(new Color(220, 220, 220));
        table.setSelectionForeground(Color.WHITE);
        table.setInstructionRowPresentation(row -> row == 1, row -> null, () -> {});

        table.setRowSelectionInterval(0, 0);

        // The PC highlight comes from the look and feel and wins over selection on the PC row.
        for (Color highlight : new Color[] {Color.PINK, new Color(0x623944)}) {
            withUiDefault("emuStudio.currentPositionBackground", highlight, () -> {
                Component current = rendered(table, 0);
                assertEquals(highlight, current.getBackground());
                assertEquals(table.getForeground(), current.getForeground());
                assertFalse(current.getFont().isBold());
            });
        }
        Component breakpoint = rendered(table, 1);
        assertEquals(table.getBackground(), breakpoint.getBackground());
        assertEquals(table.getForeground(), breakpoint.getForeground());
        assertTrue(breakpoint.getFont().isBold());

        table.setRowSelectionInterval(1, 1);

        Component selected = rendered(table, 1);
        assertEquals(table.getSelectionBackground(), selected.getBackground());
        assertEquals(table.getSelectionForeground(), selected.getForeground());
    }

    @Test
    public void breakpointTextPaintsLikeStandardBoldAtSameSize() {
        DebugTableModel model = addressModelWithPcAtRow0();
        when(model.getRowCount()).thenReturn(1);
        when(model.isRowAtCurrentInstruction(0)).thenReturn(false);
        when(model.getValueAt(0, 0)).thenReturn("CALL 1234");
        DebugTableImpl table = new DebugTableImpl(model);

        table.setInstructionRowPresentation(row -> true, row -> null, () -> {});

        for (Color background : new Color[] {Color.WHITE, DARK}) {
            table.setBackground(background);
            table.setForeground(background.equals(Color.WHITE) ? Color.BLACK : Color.WHITE);
            JLabel breakpoint = (JLabel) rendered(table, 0);
            assertTrue(breakpoint.getFont().isBold());
            assertEquals(table.getFont().getSize2D(), breakpoint.getFont().getSize2D(), 0);
            assertArrayEquals(paintedCell(plainLabelLike(breakpoint, table)), paintedCell(breakpoint));
        }

        table.setInstructionRowPresentation(row -> false, row -> null, () -> {});

        assertFalse(rendered(table, 0).getFont().isBold());
    }

    @Test
    public void selectionFocusAndPcMarkerRemainIndependentInLightAndDark() {
        Border focus = BorderFactory.createLineBorder(Color.ORANGE);
        for (Color background : new Color[] {Color.WHITE, DARK}) {
            JTable table = new JTable(new Object[][] {{"0000"}, {"0002"}}, new Object[] {"address"});
            table.setBackground(background);
            table.setForeground(background.equals(Color.WHITE) ? Color.BLACK : Color.WHITE);
            table.setSelectionBackground(new Color(38, 117, 191));
            table.setSelectionForeground(Color.WHITE);
            TextCellRenderer renderer = new TextCellRenderer(addressModelWithPcAtRow0());

            renderer.getTableCellRendererComponent(table, "0000", false, false, 0, 0);

            assertEquals(table.getBackground(), renderer.getBackground());
            assertTrue(paintedPixels(renderer.getIcon(), renderer) > 0);
            assertEquals("Current instruction (PC)", renderer.getToolTipText());

            withUiDefault("Table.focusCellHighlightBorder", focus, () -> {
                renderer.getTableCellRendererComponent(table, "0000", true, true, 0, 0);

                assertEquals(table.getSelectionBackground(), renderer.getBackground());
                assertEquals(table.getSelectionForeground(), renderer.getForeground());
                assertSame(focus, renderer.getBorder());
                assertTrue(paintedPixels(renderer.getIcon(), renderer) > 0);

                renderer.getTableCellRendererComponent(table, "0002", true, false, 1, 0);

                assertEquals(table.getSelectionBackground(), renderer.getBackground());
                assertNotSame(focus, renderer.getBorder());
                assertEquals(0, paintedPixels(renderer.getIcon(), renderer));
                assertNull(renderer.getToolTipText());
            });
        }
    }

    @Test
    public void pcMarkerStaysInAddressCellWithLabelsAndReorderedColumns() {
        JTable table = new JTable(new Object[][] {{"", "0000", "nop"}}, new Object[] {"label", "address", "instruction"});
        TextCellRenderer renderer = new TextCellRenderer(addressModelWithPcAtRow0());

        table.moveColumn(1, 2);

        renderer.getTableCellRendererComponent(table, "nop", false, false, 0, 1);
        assertNull(renderer.getIcon());
        renderer.getTableCellRendererComponent(table, "0000", false, false, 0, 2);
        assertTrue(paintedPixels(renderer.getIcon(), renderer) > 0);
    }

    @Test
    public void machineDataUsesMonospacedFontWithTableSizeAndStyle() {
        DebugTableModel model = mock(DebugTableModel.class);
        when(model.isRowAtCurrentInstruction(0)).thenReturn(true);
        JTable table = new JTable(new Object[][] {{"nop"}, {"hlt"}}, new Object[] {"instruction"});
        TextCellRenderer renderer = new TextCellRenderer(model);

        for (String family : new String[] {Font.DIALOG, Font.SANS_SERIF}) {
            table.setFont(new Font(family, Font.ITALIC, 16).deriveFont(16.5f));
            // Row 0 is the PC row, row 1 a plain one; both use the same font.
            for (int row = 0; row < 2; row++) {
                renderer.getTableCellRendererComponent(table, table.getValueAt(row, 0), false, false, row, 0);
                assertEquals(FONT_MONOSPACED.getFamily(), renderer.getFont().getFamily());
                assertEquals(16.5f, renderer.getFont().getSize2D(), 0);
                assertEquals(Font.ITALIC, renderer.getFont().getStyle());
            }
        }
    }

    /** One address column; the row 0 instruction is at PC. */
    private static DebugTableModel addressModelWithPcAtRow0() {
        DebugTableModel model = mock(DebugTableModel.class);
        when(model.getColumnCount()).thenReturn(1);
        when(model.getColumnName(0)).thenReturn("address");
        doReturn(String.class).when(model).getColumnClass(0);
        doReturn(DebuggerColumn.address("%04X")).when(model).getColumnAt(0);
        when(model.isRowAtCurrentInstruction(0)).thenReturn(true);
        return model;
    }

    private static Component rendered(JTable table, int row) {
        return table.prepareRenderer(table.getCellRenderer(row, 0), row, 0);
    }

    private static void withUiDefault(String key, Object value, Runnable test) {
        Object previous = UIManager.get(key);
        UIManager.put(key, value);
        try {
            test.run();
        } finally {
            UIManager.put(key, previous);
        }
    }

    /** A standard opaque label with the same content, font and colors as {@code rendered}. */
    private static JLabel plainLabelLike(JLabel rendered, JTable table) {
        JLabel label = new JLabel(rendered.getText(), rendered.getIcon(), rendered.getHorizontalAlignment());
        label.setFont(rendered.getFont());
        label.setBorder(rendered.getBorder());
        label.setIconTextGap(rendered.getIconTextGap());
        label.setOpaque(true);
        label.setBackground(table.getBackground());
        label.setForeground(table.getForeground());
        return label;
    }

    private static int[] paintedCell(JLabel label) {
        label.setSize(180, 30);
        BufferedImage image = new BufferedImage(180, 30, BufferedImage.TYPE_INT_RGB);
        Graphics graphics = image.createGraphics();
        label.paint(graphics);
        graphics.dispose();
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static int paintedPixels(Icon icon, Component component) {
        BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics graphics = image.createGraphics();
        icon.paintIcon(component, graphics, 0, 0);
        graphics.dispose();
        int painted = 0;
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++)
                if ((image.getRGB(x, y) >>> 24) != 0) painted++;
        return painted;
    }
}
