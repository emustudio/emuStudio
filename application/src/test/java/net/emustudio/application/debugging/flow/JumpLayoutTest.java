/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.flow;

import net.emustudio.application.debugging.flow.JumpLayout.Arrow;
import net.emustudio.application.debugging.flow.JumpLayout.Direction;
import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class JumpLayoutTest {
    // Address of a row is 100 + 2 * row; the first row is empty
    private static final int ROWS = 10;

    @Test
    public void testNestedArrowsHaveInnerLanes() {
        List<Arrow> arrows = layout(6, new Jump(118, 102), new Jump(112, 106), new Jump(108, 110), new Jump(116, 114));

        assertEquals(List.of(0, 0, 1, 2), lanes(arrows));
        assertEquals(List.of(1, 1, 3, 8), arrows.stream()
                .map(arrow -> arrow.getBottomRow() - arrow.getTopRow()).collect(Collectors.toList()));
    }

    @Test
    public void testJumpsToSameInstructionAreOneArrow() {
        List<Arrow> arrows = layout(6, new Jump(104, 110), new Jump(116, 110), new Jump(110, 110));

        assertEquals(1, arrows.size());
        assertEquals(List.of(2, 5, 8), arrows.get(0).getSourceRows());
        assertEquals(5, arrows.get(0).getTargetRow());
        assertEquals(2, arrows.get(0).getTopRow());
        assertEquals(8, arrows.get(0).getBottomRow());
        assertTrue(arrows.get(0).touches(8));
        assertFalse(arrows.get(0).touches(4));
    }

    @Test
    public void testArrowsWhichDoNotFitShareLastLane() {
        assertEquals(List.of(0, 1, 1), lanes(layout(2, new Jump(118, 102), new Jump(116, 104), new Jump(114, 106))));
    }

    @Test
    public void testOtherEndOutsideOfPage() {
        List<Arrow> arrows = layout(6,
                new Jump(110, 500), new Jump(110, 600), new Jump(110, 7), new Jump(500, 104), new Jump(7, 106),
                new Jump(7, 500));

        assertEquals(4, arrows.size());
        assertOutside(arrows.get(0), 2, Direction.DOWN, List.of(500), true);
        assertOutside(arrows.get(1), 3, Direction.UP, List.of(7), true);
        assertOutside(arrows.get(2), 5, Direction.UP, List.of(7), false);
        assertOutside(arrows.get(3), 5, Direction.DOWN, List.of(500, 600), false);
        assertEquals(List.of(0, 0, 0, 1), lanes(arrows));
    }

    private static void assertOutside(Arrow arrow, int row, Direction direction, List<Integer> addresses,
                                      boolean incoming) {
        assertEquals(row, arrow.getTopRow());
        assertEquals(row, arrow.getBottomRow());
        assertEquals(direction, arrow.getOutside());
        assertEquals(addresses, arrow.getOutsideAddresses());
        assertEquals(incoming ? row : -1, arrow.getTargetRow());
    }

    private static List<Arrow> layout(int lanes, Jump... jumps) {
        return JumpLayout.create(List.of(jumps), JumpLayoutTest::findRow, ROWS, lanes).getArrows();
    }

    private static int findRow(int address) {
        int row = (address - 100) / 2;
        return row > 0 && row < ROWS ? row : -1;
    }

    private static List<Integer> lanes(List<Arrow> arrows) {
        return arrows.stream().map(Arrow::getLane).collect(Collectors.toList());
    }
}
