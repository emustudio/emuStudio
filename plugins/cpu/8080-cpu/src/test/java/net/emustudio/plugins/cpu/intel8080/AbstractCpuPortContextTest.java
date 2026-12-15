/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.plugin.device.DeviceContext;
import org.junit.Test;

import java.util.Map;
import java.util.function.Function;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class AbstractCpuPortContextTest {
    @Test
    @SuppressWarnings("unchecked")
    public void preservesFullAddressesUnsignedBytesAndPortOwnership() {
        Context8080Impl cpu = new Context8080Impl();
        DeviceContext<Integer, Integer> owner = mock(DeviceContext.class);
        DeviceContext<Integer, Integer> contender = mock(DeviceContext.class);
        expect(owner.getName()).andStubReturn("first device");
        expect(contender.getName()).andStubReturn("second device");
        expect(owner.acceptsRead(0xAB80)).andReturn(true);
        expect(owner.acceptsRead(0xCD80)).andReturn(false);
        expect(owner.readData(0xAB80)).andReturn(0xFE);
        expect(owner.acceptsWrite(0xCD80)).andReturn(true);
        expect(owner.acceptsWrite(0xAB80)).andReturn(false);
        owner.writeData(0xCD80, 0xFF);
        replay(owner, contender);

        assertTrue(cpu.attachDevice(0x80, owner));
        assertFalse(cpu.attachDevice(0x80, contender));
        assertEquals("8080 I/O port 0x80 rejected second device. Current owner is first device.",
                AbstractCpuPortContext.portConflictMessage("8080", 0x80, contender, owner));
        cpu.detachDevice(0x80, contender);
        assertEquals((byte) 0xFE, cpu.readIO(0xAB80));
        assertEquals((byte) 0xFF, cpu.readIO(0xCD80));
        cpu.writeIO(0xCD80, (byte) 0xFF);
        cpu.writeIO(0xAB80, (byte) 0xFF);
        cpu.detachDevice(0x80, owner);
        assertEquals((byte) 0xFF, cpu.readIO(0xAB80));
        cpu.writeIO(0xCD80, (byte) 0xFF);
        verify(owner, contender);
    }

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
