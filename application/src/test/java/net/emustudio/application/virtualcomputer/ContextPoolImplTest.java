/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.application.plugins.AmbiguousContextException;
import net.emustudio.emulib.application.plugins.ContextNotFoundException;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.device.DeviceContext;
import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ContextPoolImplTest {
    private static final String CLOCK = ClockContext.class.getName();
    private static final String DEVICE = DeviceContext.class.getName();

    private final Set<String> connections = new HashSet<>();
    private ContextPoolImpl pools;

    public interface ClockContext extends Context {
    }

    public interface FastClockContext extends ClockContext {
    }

    private static final class Clock implements FastClockContext {
    }

    @Before
    public void setUp() {
        pools = new ContextPoolImpl((a, b) -> connections.contains(Math.min(a, b) + "-" + Math.max(a, b)));
    }

    private void connect(long a, long b) {
        connections.add(Math.min(a, b) + "-" + Math.max(a, b));
    }

    private static PluginDescriptor descriptor(String provides) {
        return PluginDescriptor.parse(
                "type: device\npluginClass: test.Plugin\ntitle: Test\nversion: 1.0.0\ncategory: other\nprovides:\n" + provides, "test"
        );
    }

    private static String provides(String context) {
        return "  - context: " + context + "\n";
    }

    private static String provides(String context, String id) {
        return "  - context: " + context + "\n    id: " + id + "\n";
    }

    @Test
    public void testConnectedPluginFindsContext() throws Exception {
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool user = pools.forPlugin(1, descriptor(provides(DEVICE)));
        Clock clock = new Clock();
        provider.register(ClockContext.class, clock);
        connect(0, 1);

        assertSame(clock, user.getOrThrow(ClockContext.class));
        assertSame(clock, pools.findRegistered(0, FastClockContext.class).orElseThrow());
    }

    @Test
    public void testContextOfUnconnectedOrSamePluginIsNotFound() throws Exception {
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool user = pools.forPlugin(1, descriptor(provides(DEVICE)));
        provider.register(ClockContext.class, new Clock());

        assertTrue(user.get(ClockContext.class).isEmpty());
        assertTrue(provider.get(ClockContext.class).isEmpty());
        assertThrows(ContextNotFoundException.class, () -> user.getOrThrow(ClockContext.class));
    }

    @Test
    public void testContextIsFoundOnlyByTheRegisteredType() throws Exception {
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool user = pools.forPlugin(1, descriptor(provides(DEVICE)));
        provider.register(ClockContext.class, new Clock());
        connect(0, 1);

        assertTrue(user.get(FastClockContext.class).isEmpty());
    }

    @Test
    public void testSameContextsAreDistinguishedByIds() throws Exception {
        ContextPool first = pools.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool second = pools.forPlugin(1, descriptor(provides(CLOCK, "second")));
        ContextPool third = pools.forPlugin(2, descriptor(provides(CLOCK)));
        ContextPool user = pools.forPlugin(3, descriptor(provides(DEVICE)));
        Clock firstClock = new Clock();
        Clock secondClock = new Clock();
        first.register(ClockContext.class, firstClock);
        second.register(ClockContext.class, "second", secondClock);
        third.register(ClockContext.class, new Clock());
        connect(0, 3);
        connect(1, 3);

        assertSame(firstClock, user.getOrThrow(ClockContext.class));
        assertSame(secondClock, user.getOrThrow(ClockContext.class, "second"));

        connect(2, 3);
        assertThrows(AmbiguousContextException.class, () -> user.get(ClockContext.class));
    }

    @Test
    public void testRegistrationEndsAfterConstructor() {
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        pools.closeRegistration(0);

        assertThrows(IllegalStateException.class, () -> provider.register(ClockContext.class, new Clock()));
    }

    @Test
    public void testContextMustBeDeclaredInDescriptor() {
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK, "other")));

        assertThrows(IllegalArgumentException.class, () -> provider.register(ClockContext.class, new Clock()));
        assertThrows(IllegalArgumentException.class, () -> provider.register(FastClockContext.class, "other", new Clock()));
    }

    @Test
    public void testContextTypeMustBeInterface() {
        ContextPool provider = pools.forPlugin(0, descriptor(provides(Clock.class.getName())));

        assertThrows(IllegalArgumentException.class, () -> provider.register(Clock.class, new Clock()));
    }

    @Test
    public void testContextCannotBeRegisteredTwice() {
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        provider.register(ClockContext.class, new Clock());

        assertThrows(IllegalStateException.class, () -> provider.register(ClockContext.class, new Clock()));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testCellTypeMustMatchDescriptor() {
        ContextPool provider = pools.forPlugin(0, descriptor(provides(DEVICE) + "    cellType: java.lang.Byte\n"));
        DeviceContext<Short> device = mock(DeviceContext.class);
        when(device.getDataType()).thenReturn(Short.class);

        assertThrows(IllegalArgumentException.class, () -> provider.register(DeviceContext.class, device));
    }

    @Test
    public void testPluginGetsOnlyOnePool() {
        pools.forPlugin(0, descriptor(provides(CLOCK)));

        assertThrows(IllegalStateException.class, () -> pools.forPlugin(0, descriptor(provides(CLOCK))));
    }
}
