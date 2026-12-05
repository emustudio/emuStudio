/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import org.easymock.Capture;
import org.junit.Test;

import static org.easymock.EasyMock.capture;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.newCapture;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class DeviceImplTest {
    private static final int CONTROL = 3;

    private final Capture<PitContext> registeredTimer = newCapture();

    @Test
    public void initializationLetsTheFirstTwoChannelsRunWhileChannelTwoWaitsForItsGate() {
        DeviceImpl device = createDevice(17L);
        PitContext timer = registeredTimer.getValue();

        // Program all three channels through the same context the motherboard receives.
        device.initialize();
        timer.write(CONTROL, 0x10); // Channel 0, mode 0, low byte only.
        timer.write(0, 1);
        timer.write(CONTROL, 0x50); // Channel 1, same format.
        timer.write(1, 1);
        timer.write(CONTROL, 0x90); // Channel 2, same format.
        timer.write(2, 1);
        int channelZeroEvents = timer.advance(0, 1);
        int channelOneEvents = timer.advance(1, 1);
        int channelTwoEvents = timer.advance(2, 1);

        assertEquals(1, channelZeroEvents);
        assertEquals(1, channelOneEvents);
        assertEquals(0, channelTwoEvents);

        timer.gate(2, true);
        int channelTwoEventsAfterEnabling = timer.advance(2, 1);

        assertEquals(1, channelTwoEventsAfterEnabling);
    }

    @Test
    public void resetClearsAPeriodicTimerAndRestoresChannelTwosDefaultGate() {
        DeviceImpl device = createDevice(17L);
        device.initialize();
        PitContext timer = registeredTimer.getValue();

        // Leave channel 2 running with an unread latched byte and a half-written reload.
        timer.gate(2, true);
        timer.write(CONTROL, 0xb4); // Channel 2, mode 2, low byte then high byte.
        timer.write(2, 0x34);
        timer.write(2, 0x12);
        timer.write(CONTROL, 0x80); // Latch channel 2.
        timer.read(2);
        timer.write(2, 0xff);

        device.reset();
        int resetLowByte = timer.read(2);
        int resetHighByte = timer.read(2);
        int eventsFromOldTimer = timer.advance(2, 5_000);
        boolean resetOutput = timer.output(2);

        assertEquals(0, resetLowByte);
        assertEquals(0, resetHighByte);
        assertEquals(0, eventsFromOldTimer);
        assertFalse(resetOutput);

        // Use the reset access format and mode to program a fresh one-shot count.
        timer.write(2, 2);
        timer.write(2, 0);
        int eventsWhileGateIsLow = timer.advance(2, 2);
        timer.gate(2, true);
        int earlyEvents = timer.advance(2, 1);
        int terminalEvents = timer.advance(2, 1);
        int laterEvents = timer.advance(2, 2);

        assertEquals(0, eventsWhileGateIsLow);
        assertEquals(0, earlyEvents);
        assertEquals(1, terminalEvents);
        assertEquals(0, laterEvents);
    }

    private DeviceImpl createDevice(long pluginId) {
        ContextPool contextPool = createMock(ContextPool.class);
        contextPool.register(eq(pluginId), capture(registeredTimer), eq(PitContext.class));
        ApplicationApi applicationApi = createMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool);
        replay(contextPool, applicationApi);

        DeviceImpl device = new DeviceImpl(pluginId, applicationApi, PluginSettings.UNAVAILABLE);
        verify(contextPool, applicationApi);
        return device;
    }
}
