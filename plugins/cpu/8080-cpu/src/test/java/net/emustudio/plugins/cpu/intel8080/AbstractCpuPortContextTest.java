/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import org.junit.Test;

import java.util.Map;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;

public class AbstractCpuPortContextTest {
    @Test
    public void describesAliasedPortsWithAnExactMask() {
        assertEquals("(port & 0x7E) == 0x00 -> device",
                AbstractCpuPortContext.describePortAssignments(
                        Map.of(0, "device", 1, "device", 128, "device", 129, "device"), Function.identity()));
    }

    @Test
    public void listsRangesWhenAMaskWouldIncludeUnassignedPorts() {
        assertEquals("0x00–0x01/0x80 -> device" + System.lineSeparator() + "  0xFF -> other device",
                AbstractCpuPortContext.describePortAssignments(
                        Map.of(0, "device", 1, "device", 128, "device", 255, "other device"), Function.identity()));
    }
}
