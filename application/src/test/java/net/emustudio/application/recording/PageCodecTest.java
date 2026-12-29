/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.recording;

import net.emustudio.emulib.plugin.cpu.CPU;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class PageCodecTest {

    @Test
    public void testDecodedPageIsTheSameAsEncoded() throws Exception {
        long[] start = {1, -1, 0xFFFF_FFFF_FFL};
        List<Step> steps = List.of(
                new Step(1000, 0x100, "load a, 0x2A", null, 0x102, 7, CPU.RunState.STATE_RUNNING, false,
                        Step.RegisterChanges.NONE, Step.RegisterChanges.between(start, new long[]{0x2A, -1, 0xFFFF_FFFF_FFL}),
                        List.of(Step.Access.cell(0x1000, Value.number(0x2A, 8))), List.of(), List.of(), List.of()),
                new Step(1001, 0x102, "out a, 0x01", null, 0x104, 7, CPU.RunState.STATE_RUNNING, false,
                        Step.RegisterChanges.NONE, Step.RegisterChanges.NONE,
                        List.of(Step.Access.cell(3, Value.text("three")), Step.Access.cell(4, Value.number(4, 32))),
                        List.of(Step.Access.cell(0xFFFF, Value.number(0x80, 8)), Step.Access.range(0, 0x3FFF)),
                        List.of(new Step.Transfer("port", 1, Value.text("ready"))),
                        List.of(new Step.Transfer("port", 1, Value.number(0x2A, 8)))),
                new Step(1002, 0x38, "rst 7", "INT 7", 0x38, 0, CPU.RunState.STATE_STOPPED_BREAK, true,
                        Step.RegisterChanges.between(new long[]{0x2A, -1, 0xFFFF_FFFF_FFL}, new long[]{0x2A, 5, 0}),
                        Step.RegisterChanges.NONE, List.of(), List.of(), List.of(), List.of()),
                new Step(1003, 0x38, "out a, 0x01", "INT 7", 0x3A, 7, CPU.RunState.STATE_RUNNING, false,
                        Step.RegisterChanges.NONE, Step.RegisterChanges.NONE, List.of(), List.of(), List.of(),
                        List.of(new Step.Transfer("port", 1, Value.text("ready"))))
        );
        PageCodec.Writer writer = new PageCodec.Writer(1000, start);
        steps.forEach(writer::add);

        Page page = PageCodec.decode(writer.toPage(), start.length);

        assertEquals(1000, page.getFirstIndex());
        assertEquals(steps, page.getSteps());
        assertArrayEquals(start, page.getStateBefore(0));
        assertArrayEquals(new long[]{0x2A, 5, 0}, page.getStateAfter(3));
    }
}
