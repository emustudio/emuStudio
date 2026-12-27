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
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ContextPoolImplTest {
    private static final String CLOCK = ClockContext.class.getName();
    private static final String DEVICE = DeviceContext.class.getName();
    private static final String DEFAULT = "default";

    public interface ClockContext extends Context {
    }

    public interface FastClockContext extends ClockContext {
    }

    private static final class Clock implements FastClockContext {
    }

    @SafeVarargs
    private static ContextPoolImpl pools(Wiring.Link<Long>... links) {
        return new ContextPoolImpl(new Wiring<>(List.of(links)));
    }

    private static Wiring.Link<Long> link(long from, long to) {
        return new Wiring.Link<>(from, DEFAULT, to, DEFAULT, false);
    }

    private static Wiring.Link<Long> link(long from, String fromId, long to, String toId) {
        return new Wiring.Link<>(from, fromId, to, toId, false);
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
        ContextPoolImpl pools = pools(link(1, 0));
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool user = pools.forPlugin(1, descriptor(provides(DEVICE)));
        Clock clock = new Clock();
        provider.register(ClockContext.class, clock);

        assertSame(clock, user.getOrThrow(ClockContext.class));
        assertSame(clock, pools.findRegistered(0, FastClockContext.class).orElseThrow());
    }

    @Test
    public void testConnectionLeadsFromItsStartUnlessBidirectional() throws Exception {
        ContextPoolImpl oneWay = pools(link(0, 1));
        ContextPool provider = oneWay.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool user = oneWay.forPlugin(1, descriptor(provides(DEVICE)));
        provider.register(ClockContext.class, new Clock());

        assertTrue(user.get(ClockContext.class).isEmpty());

        ContextPoolImpl bothWays = pools(new Wiring.Link<>(0L, DEFAULT, 1L, DEFAULT, true));
        Clock clock = new Clock();
        bothWays.forPlugin(0, descriptor(provides(CLOCK))).register(ClockContext.class, clock);

        assertSame(clock, bothWays.forPlugin(1, descriptor(provides(DEVICE))).getOrThrow(ClockContext.class));
    }

    @Test
    public void testContextOfUnconnectedOrSamePluginIsNotFound() throws Exception {
        ContextPoolImpl pools = pools(link(0, 0));
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool user = pools.forPlugin(1, descriptor(provides(DEVICE)));
        provider.register(ClockContext.class, new Clock());

        assertTrue(user.get(ClockContext.class).isEmpty());
        assertTrue(provider.get(ClockContext.class).isEmpty());
        assertThrows(ContextNotFoundException.class, () -> user.getOrThrow(ClockContext.class));
    }

    @Test
    public void testContextIsFoundOnlyByTheRegisteredType() throws Exception {
        ContextPoolImpl pools = pools(link(1, 0));
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool user = pools.forPlugin(1, descriptor(provides(DEVICE)));
        provider.register(ClockContext.class, new Clock());

        assertTrue(user.get(FastClockContext.class).isEmpty());
    }

    @Test
    public void testWithoutConnectionIdsContextsAreFoundByRegisteredIds() throws Exception {
        ContextPoolImpl pools = pools(link(2, 0), link(2, 1));
        ContextPool first = pools.forPlugin(0, descriptor(provides(CLOCK)));
        ContextPool second = pools.forPlugin(1, descriptor(provides(CLOCK, "second")));
        ContextPool user = pools.forPlugin(2, descriptor(provides(DEVICE)));
        Clock firstClock = new Clock();
        Clock secondClock = new Clock();
        first.register(ClockContext.class, firstClock);
        second.register(ClockContext.class, "second", secondClock);

        assertSame(firstClock, user.getOrThrow(ClockContext.class));
        assertSame(secondClock, user.getOrThrow(ClockContext.class, "second"));
    }

    @Test
    public void testSameContextsOfTwoPluginsAreAmbiguous() {
        ContextPoolImpl pools = pools(link(2, 0), link(2, 1));
        pools.forPlugin(0, descriptor(provides(CLOCK))).register(ClockContext.class, new Clock());
        pools.forPlugin(1, descriptor(provides(CLOCK))).register(ClockContext.class, new Clock());
        ContextPool user = pools.forPlugin(2, descriptor(provides(DEVICE)));

        assertThrows(AmbiguousContextException.class, () -> user.get(ClockContext.class));
        assertThrows(AmbiguousContextException.class, () -> user.getOrThrow(ClockContext.class));
    }

    @Test
    public void testConnectionIdsTellSameContextsApart() throws Exception {
        for (boolean reversed : new boolean[]{false, true}) {
            long input = reversed ? 1 : 0;
            long output = reversed ? 0 : 1;
            ContextPoolImpl pools = reversed
                    ? pools(link(2, "output", output, DEFAULT), link(2, "input", input, DEFAULT))
                    : pools(link(2, "input", input, DEFAULT), link(2, "output", output, DEFAULT));
            Clock inputClock = new Clock();
            Clock outputClock = new Clock();
            pools.forPlugin(input, descriptor(provides(CLOCK))).register(ClockContext.class, inputClock);
            pools.forPlugin(output, descriptor(provides(CLOCK))).register(ClockContext.class, outputClock);
            ContextPool user = pools.forPlugin(2, descriptor(provides(DEVICE)));

            assertSame(inputClock, user.getOrThrow(ClockContext.class, "input"));
            assertSame(outputClock, user.getOrThrow(ClockContext.class, "output"));
            assertThrows(AmbiguousContextException.class, () -> user.get(ClockContext.class));
        }
    }

    @Test
    public void testConnectionIdAtOtherEndSelectsContext() throws Exception {
        ContextPoolImpl pools = pools(link(1, "clock", 0, "second"));
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK) + provides(CLOCK, "second")));
        Clock secondClock = new Clock();
        provider.register(ClockContext.class, new Clock());
        provider.register(ClockContext.class, "second", secondClock);
        ContextPool user = pools.forPlugin(1, descriptor(provides(DEVICE)));

        assertSame(secondClock, user.getOrThrow(ClockContext.class, "clock"));
    }

    @Test
    public void testOnlyConnectionsWithTheIdAreFollowed() throws Exception {
        ContextPoolImpl pools = pools(link(2, "main", 0, DEFAULT), link(2, 1));
        Clock mainClock = new Clock();
        Clock otherClock = new Clock();
        pools.forPlugin(0, descriptor(provides(CLOCK))).register(ClockContext.class, mainClock);
        pools.forPlugin(1, descriptor(provides(CLOCK) + provides(CLOCK, "main")))
                .register(ClockContext.class, otherClock);
        ContextPool user = pools.forPlugin(2, descriptor(provides(DEVICE)));

        assertSame(mainClock, user.getOrThrow(ClockContext.class, "main"));
        assertSame(otherClock, user.getOrThrow(ClockContext.class));
    }

    @Test
    public void testConnectionWithIdToPluginWithoutContextFindsNothing() {
        ContextPoolImpl pools = pools(link(2, "main", 0, DEFAULT), link(2, 1));
        pools.forPlugin(0, descriptor(provides(DEVICE)));
        pools.forPlugin(1, descriptor(provides(CLOCK, "main"))).register(ClockContext.class, "main", new Clock());
        ContextPool user = pools.forPlugin(2, descriptor(provides(DEVICE)));

        assertThrows(ContextNotFoundException.class, () -> user.getOrThrow(ClockContext.class, "main"));
    }

    @Test
    public void testRegistrationEndsAfterConstructor() {
        ContextPoolImpl pools = pools();
        ContextPool provider = pools.forPlugin(0, descriptor(provides(CLOCK)));
        pools.closeRegistration(0);

        assertThrows(IllegalStateException.class, () -> provider.register(ClockContext.class, new Clock()));
    }

    @Test
    public void testContextMustBeDeclaredInDescriptor() {
        ContextPool provider = pools().forPlugin(0, descriptor(provides(CLOCK, "other")));

        assertThrows(IllegalArgumentException.class, () -> provider.register(ClockContext.class, new Clock()));
        assertThrows(IllegalArgumentException.class, () -> provider.register(FastClockContext.class, "other", new Clock()));
    }

    @Test
    public void testContextTypeMustBeInterface() {
        ContextPool provider = pools().forPlugin(0, descriptor(provides(Clock.class.getName())));

        assertThrows(IllegalArgumentException.class, () -> provider.register(Clock.class, new Clock()));
    }

    @Test
    public void testContextCannotBeRegisteredTwice() {
        ContextPool provider = pools().forPlugin(0, descriptor(provides(CLOCK)));
        provider.register(ClockContext.class, new Clock());

        assertThrows(IllegalStateException.class, () -> provider.register(ClockContext.class, new Clock()));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testCellTypeMustMatchDescriptor() {
        ContextPool provider = pools().forPlugin(0, descriptor(provides(DEVICE) + "    cellType: java.lang.Byte\n"));
        DeviceContext<Short> device = mock(DeviceContext.class);
        when(device.getDataType()).thenReturn(Short.class);

        assertThrows(IllegalArgumentException.class, () -> provider.register(DeviceContext.class, device));
    }

    @Test
    public void testPluginGetsOnlyOnePool() {
        ContextPoolImpl pools = pools();
        pools.forPlugin(0, descriptor(provides(CLOCK)));

        assertThrows(IllegalStateException.class, () -> pools.forPlugin(0, descriptor(provides(CLOCK))));
    }
}
