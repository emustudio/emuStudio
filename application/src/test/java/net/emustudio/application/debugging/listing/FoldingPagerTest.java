/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.listing;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class FoldingPagerTest {
    private static final int LOAD = 1; // 3 bytes
    private static final int JUMP_RELATIVE = 2; // 2 bytes
    private static final int INVALID = 0xFF;
    private static final int ROWS = 5;
    private static final int MIDDLE = ROWS / 2;

    private final AnnotationStore annotations = new AnnotationStore();
    private int[] memory = new int[1000];
    private int current;
    private int decoded;
    private final FoldingPager pager = create();

    @Test
    public void testRepeatsAreOneRowAndOperandsStayInTheirInstruction() {
        write(100, LOAD, 0, 0);
        write(500, LOAD, 7, 0, LOAD, 7, 0, LOAD, 7, 0, LOAD, 8, 0);
        current = 500;

        assertPage("100 x1", "103 x397", "500 x3", "509 x1", "512 x488");
    }

    @Test
    public void testRepeatsWithDifferentMeaningOrInvalidAreNotFolded() {
        write(0, JUMP_RELATIVE, 5, JUMP_RELATIVE, 5, INVALID, INVALID);

        assertPage("0 x1", "2 x1", "4 x1");
    }

    @Test
    public void testRowBeginsAtCurrentInstructionAndAnnotations() {
        current = 400;
        assertPage("0 x400", "400 x600");

        annotations.forPlugin(1).add(450, 451, Annotations.Kind.LABEL, "label");
        annotations.add(Annotation.ofUser(460, 463, Annotations.Kind.COMMENT, "comment"));
        annotations.setUserBreakpoint(390, true);
        pager.refresh();

        assertPage("390 x1", "391 x9", "400 x50", "450 x10", "460 x3");
    }

    @Test
    public void testChangedMemoryIsReadAfterRefresh() {
        assertPage("0 x1000");
        write(10, LOAD);
        pager.refresh();
        assertPage("0 x10", "10 x1", "13 x987");
    }

    @Test
    public void testExpandedRunCanBeCollapsedFromAnyOfItsRowsAndKeepsItsRow() {
        write(100, LOAD, 1, 1);
        current = 100;
        assertPage("0 x100", "100 x1", "103 x897");

        pager.toggle(1);
        assertEquals(0, pager.rowToLocation(current, 1));
        assertPage("0 x1", "1 x1", "2 x1", "3 x1");
        assertTrue(pager.isExpanded(1));
        assertFalse(pager.isExpanded(2));

        pager.toggle(3);
        assertPage("0 x100", "100 x1", "103 x897");
        assertEquals(0, pager.rowToLocation(current, 1));
    }

    @Test
    public void testPageFollowsCpuAgainAfterExpanding() {
        write(100, LOAD, 1, 1);
        current = 100;
        pager.toggle(1);
        assertFalse(pager.isRowAtCurrentInstruction(MIDDLE));

        current = 103;
        assertTrue(pager.isRowAtCurrentInstruction(MIDDLE));
    }

    @Test
    public void testFindsRowOfFoldedInstruction() {
        write(100, LOAD, 1, 1, LOAD, 1, 1, LOAD, 1, 1);
        current = 100;

        assertEquals(MIDDLE, pager.findRow(100));
        assertEquals(MIDDLE, pager.findRow(106));
        assertEquals(-1, pager.findRow(107));
        assertEquals(MIDDLE - 1, pager.findRow(50));
        assertEquals(MIDDLE + 1, pager.findRow(999));
        assertEquals(-1, pager.findRow(1000));
    }

    @Test
    public void testPagesFollowEachOther() {
        for (int i = 0; i < 300; i += 3) {
            write(i, LOAD, i / 3, LOAD); // decoding which starts at the last cell never gets to the right address
        }
        current = 6;
        List<Integer> forward = new ArrayList<>(List.of(0));
        while (!forward.contains(300)) {
            assertEquals((int) forward.remove(forward.size() - 1), location(0));
            addLocations(forward);
            pager.pageNext();
        }
        List<Integer> expected = IntStream.rangeClosed(0, 100).map(i -> 3 * i).boxed().collect(Collectors.toList());
        assertEquals(expected, forward);

        pager.pageLast();
        assertEquals(300, location(ROWS - 1));
        for (int i = 0; i < 40; i++) {
            int first = location(0);
            pager.pagePrevious();
            assertTrue(location(0) == 0 || location(ROWS - 1) == first);
        }
        assertEquals(0, location(0));
    }

    @Test
    public void testHugeRunIsDecodedJustOnceOrTwice() {
        memory = new int[1 << 20];
        current = 1 << 19;

        assertPage("0 x524288", "524288 x524288");
        assertTrue("Decoded " + decoded, decoded < 50);

        decoded = 0;
        assertPage("0 x524288", "524288 x524288");
        assertEquals(0, decoded);
    }

    private void write(int address, int... values) {
        System.arraycopy(values, 0, memory, address, values.length);
    }

    private int location(int row) {
        return pager.rowToLocation(current, row);
    }

    private void addLocations(List<Integer> locations) {
        for (int row = 0; row < ROWS; row++) {
            if (location(row) >= 0) {
                locations.add(location(row));
            }
        }
    }

    private void assertPage(String... expected) {
        List<String> rows = new ArrayList<>();
        for (int row = 0; row < ROWS; row++) {
            if (location(row) >= 0) {
                rows.add(location(row) + " x" + pager.getRepeats(row));
            }
        }
        assertEquals(List.of(expected), rows);
    }

    private FoldingPager create() {
        FoldingPager created = new FoldingPager(
                new TestDecoder(), location -> memory[location], () -> memory.length, () -> current, annotations
        );
        created.setInstructionsPerPage(ROWS);
        return created;
    }

    private final class TestDecoder implements Decoder {
        @Override
        public DecodedInstruction decode(int location) throws InvalidInstructionException {
            decoded++;
            int opcode = memory[location];
            if (opcode == INVALID) {
                throw new InvalidInstructionException("invalid");
            }
            int length = opcode == LOAD ? 3 : opcode == JUMP_RELATIVE ? 2 : 1;
            DecodedInstruction instruction = mock(DecodedInstruction.class);
            when(instruction.getLength()).thenReturn(length);
            when(instruction.getText()).thenReturn(
                    opcode == JUMP_RELATIVE ? "jr " + (location + 2 + memory[location + 1]) : "op " + opcode
            );
            return instruction;
        }
    }
}
