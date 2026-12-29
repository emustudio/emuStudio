/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class MemoryTableModelTest {
    private final MemoryContextImpl memory = new MemoryContextImpl(2, 0x8000);
    private final Annotations annotations = createNiceMock(Annotations.class);
    private final CPUContext cpu = createNiceMock(CPUContext.class);
    private final MemoryTableModel model = new MemoryTableModel(memory, annotations, Optional.of(cpu));

    @Before
    public void setUp() {
        expect(cpu.getInstructionLocation()).andReturn(0xFFFF).anyTimes();
        expect(annotations.contains(0x9005, Annotations.Kind.LABEL)).andReturn(true).anyTimes();
        expect(annotations.contains(0x15, Annotations.Kind.LABEL)).andReturn(true).anyTimes();
        expect(annotations.get(0x15)).andReturn(List.of()).anyTimes();
        expect(annotations.get(0x9005)).andReturn(List.of(
                Annotation.ofPlugin(1, 0x9005, 0x9006, Annotations.Kind.LABEL, "start", null),
                Annotation.ofPlugin(1, 0x9005, 0x9006, Annotations.Kind.SOURCE, "nop", null)
        )).anyTimes();
        replay(cpu, annotations);
    }

    @Test
    public void testAnnotationsMarkCellsOfSelectedBank() {
        Annotation comment = Annotation.ofUser(0x20, 0x30, Annotations.Kind.COMMENT, "first\n second");
        Annotation source = Annotation.ofPlugin(1, 0x21, 0x22, Annotations.Kind.SOURCE, "nop", null);
        Annotations annotations = createNiceMock(Annotations.class);
        expect(annotations.contains(0x21, Annotations.Kind.COMMENT)).andReturn(true).anyTimes();
        expect(annotations.get(0x21)).andReturn(List.of(comment, source)).anyTimes();
        expect(annotations.getColor(comment)).andReturn(OptionalInt.of(0x0A64FF)).anyTimes();
        expect(annotations.getColor(source)).andReturn(OptionalInt.of(1)).anyTimes();
        replay(annotations);
        MemoryTableModel model = new MemoryTableModel(memory, annotations, Optional.empty());

        assertEquals(List.of(0x0A64FF), model.getCell(2, 2).getMarks());
        assertTrue(model.getCell(2, 2).getTooltip().startsWith("Annotation: first second"));
        assertEquals(List.of(), model.getCell(2, 3).getMarks());
        assertEquals(List.of(), model.getCell(2, MemoryTableModel.COLUMN_ADDRESS).getMarks());
    }

    @Test
    public void testRowsHaveAddressAnd16Cells() {
        assertEquals(16, model.getRowCount());
        assertEquals(17, model.getColumns().size());
        assertEquals("", model.getColumns().get(0).getName());
        assertEquals("00", model.getColumns().get(1).getName());
        assertEquals("0F", model.getColumns().get(16).getName());
        assertEquals("0020", model.getCell(2, 0).getText());
        assertFalse(model.getCell(2, 0).isEditable());
    }

    @Test
    public void testPageHas256Cells() {
        memory.write(0x1234, (byte) 0x42);

        assertEquals(256, model.getPageCount());
        model.setPage(0x12);

        assertEquals("1230", model.getCell(3, 0).getText());
        assertEquals("42", model.getCell(3, 5).getText());
        assertEquals(0x1234, model.address(MemoryTableModel.row(0x1234), MemoryTableModel.column(0x1234)));
        assertThrows(IndexOutOfBoundsException.class, () -> model.setPage(256));
        assertThrows(IndexOutOfBoundsException.class, () -> model.setPage(-1));
    }

    @Test
    public void testLastPageEndsWithMemory() {
        MemoryTableModel small = new MemoryTableModel(new MemoryContextImpl(0x112, 1, 0), annotations, Optional.empty());

        assertEquals(2, small.getPageCount());
        small.setPage(1);

        assertEquals("0110", small.getCell(1, 0).getText());
        assertEquals("00", small.getCell(1, 2).getText());
        assertTrue(small.getCell(1, 2).isEditable());
        assertEquals("", small.getCell(1, 3).getText());
        assertEquals(Set.of(), small.getCell(1, 3).getStyle());
        assertEquals("", small.getCell(1, 3).getTooltip());
        assertFalse(small.getCell(1, 3).isEditable());
        assertEquals("", small.getCell(2, 0).getText());
    }

    @Test
    public void testAddressesOfLargeMemoryHaveFiveDigits() {
        MemoryTableModel large = new MemoryTableModel(new MemoryContextImpl(1024 * 1024, 1, 0), annotations, Optional.empty());

        large.setPage(large.getPageCount() - 1);

        assertEquals("FFFF0", large.getCell(15, 0).getText());
        assertEquals(5, large.getColumns().get(0).getLength());
    }

    @Test
    public void testCellsShowHexadecimalValuesOrCharacters() {
        memory.write(0x21, (byte) 0x41);
        memory.write(0x22, (byte) 0x0A);

        assertEquals("41", model.getCell(2, 2).getText());
        assertEquals("0A", model.getCell(2, 3).getText());
        model.setAscii(true);
        assertEquals("A", model.getCell(2, 2).getText());
        assertEquals(".", model.getCell(2, 3).getText());
    }

    @Test
    public void testEditedCellIsWrittenToShownBank() {
        model.setBank(1);

        model.edit(0, 1, "3E");

        assertEquals(0x3E, memory.peekBank(1, 0));
        assertEquals(0, memory.peekBank(0, 0));
        assertEquals(0, memory.getSelectedBank());
        assertEquals("3E", model.getCell(0, 1).getText());
    }

    @Test
    public void testCellAcceptsNumbersInAnyRadix() {
        assertEquals(0x0A, MemoryTableModel.parseValue("a", false));
        assertEquals(0x3E, MemoryTableModel.parseValue(" 3e ", false));
        assertEquals(0x3E, MemoryTableModel.parseValue("0x3E", false));
        assertEquals(62, MemoryTableModel.parseValue("62d", false));
        assertEquals(5, MemoryTableModel.parseValue("101b", false));
        assertEquals((byte) 0xFF, MemoryTableModel.parseValue("255d", false));
        assertEquals((byte) 0xFF, MemoryTableModel.parseValue("-1", false));
    }

    @Test
    public void testCellInAsciiViewAcceptsCharacter() {
        assertEquals('7', MemoryTableModel.parseValue("7", true));
        assertEquals(0x37, MemoryTableModel.parseValue("0x37", true));
    }

    @Test
    public void testCellRejectsValuesOutOfByte() {
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("256d", false));
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("-129", false));
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("xyz", false));
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("", false));
        assertThrows(IllegalArgumentException.class, () -> MemoryTableModel.parseValue("\u0100", true));
    }

    @Test
    public void testRomCellIsReadOnly() {
        memory.setReadOnly(new AddressRange(0x9010, 0x9010), true);
        model.setPage(0x90);

        assertEquals(Set.of(Style.HIGHLIGHT, Style.ERROR), model.getCell(1, 1).getStyle());
        assertEquals("Read-only memory", model.getCell(1, 1).getTooltip());
        assertFalse(model.getCell(1, 1).isEditable());
        assertThrows(IllegalArgumentException.class, () -> model.edit(1, 1, "1"));
        assertEquals(Set.of(), model.getCell(1, 2).getStyle());
        assertTrue(model.getCell(1, 2).isEditable());
    }

    @Test
    public void testFoundCellsAreHighlighted() {
        model.setPage(0x90);
        model.setFound(0x901F, 2);

        assertEquals(Set.of(), model.getCell(1, 15).getStyle());
        assertEquals(Set.of(Style.HIGHLIGHT), model.getCell(1, 16).getStyle());
        assertEquals(Set.of(Style.HIGHLIGHT), model.getCell(2, 1).getStyle());
        assertEquals(Set.of(), model.getCell(2, 2).getStyle());

        model.setFound(0, 0);
        assertEquals(Set.of(), model.getCell(1, 16).getStyle());
    }

    @Test
    public void testLabelIsBeforeRom() {
        memory.setReadOnly(new AddressRange(0x9005, 0x9005), true);
        model.setPage(0x90);

        assertEquals(Set.of(Style.HIGHLIGHT, Style.MUTED), model.getCell(0, 6).getStyle());
        assertEquals("Label: start\nRead-only memory", model.getCell(0, 6).getTooltip());
        assertEquals("start", model.getLabels(0x9005));
    }

    @Test
    public void testCurrentInstructionIsBeforeRom() {
        memory.setReadOnly(new AddressRange(0xFFFF, 0xFFFF), true);
        model.setPage(0xFF);

        assertEquals(Set.of(Style.HIGHLIGHT, Style.ERROR, Style.MUTED), model.getCell(15, 16).getStyle());
        assertEquals("Current instruction\nRead-only memory", model.getCell(15, 16).getTooltip());
    }

    @Test
    public void testLabelInBankedMemoryIsOnlyInSelectedBank() {
        assertEquals(Set.of(Style.HIGHLIGHT, Style.MUTED), model.getCell(1, 6).getStyle());

        model.setBank(1);

        assertEquals(Set.of(Style.HIGHLIGHT, Style.WARNING), model.getCell(1, 6).getStyle());
        assertEquals("Banked memory", model.getCell(1, 6).getTooltip());
    }

    @Test
    public void testMissingBankCannotBeShown() {
        assertThrows(IndexOutOfBoundsException.class, () -> model.setBank(2));
        assertEquals(0, model.getBank());
    }
}
