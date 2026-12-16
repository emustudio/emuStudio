/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpit;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import org.easymock.Capture;
import org.junit.Test;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class DeviceImplTest {
    private static final int CONTROL = 3;

    @Test
    public void registeredTimerGatesOnlyChannelTwoOffAndResetClearsGuestProgramming() {
        long deviceId = 17L;
        ContextPool contextPool = createMock(ContextPool.class);
        Capture<PitContext> registeredTimer = newCapture();
        contextPool.register(eq(deviceId), capture(registeredTimer), eq(PitContext.class));
        ApplicationApi applicationApi = createMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool);
        replay(contextPool, applicationApi);

        DeviceImpl device = new DeviceImpl(deviceId, applicationApi, PluginSettings.UNAVAILABLE);
        PitContext timer = registeredTimer.getValue();
        verify(contextPool, applicationApi);

        for (int channel = 0; channel < 3; channel++) {
            timer.writeData(CONTROL, channel << 6 | 0x10); // Mode 0, low byte only.
            timer.writeData(channel, 1);
        }
        assertEquals(1, timer.advance(0, 1));
        assertEquals(1, timer.advance(1, 1));
        assertEquals("Channel 2 waits for its gate", 0, timer.advance(2, 1));

        // Leave channel 2 running with a pending latch byte and a half-written reload.
        timer.gate(2, true);
        timer.writeData(CONTROL, 0xb4); // Channel 2, mode 2, low byte then high byte.
        timer.writeData(2, 0x34);
        timer.writeData(2, 0x12);
        timer.writeData(CONTROL, 0x80);
        timer.readData(2);
        timer.writeData(2, 0xff);

        device.reset();

        assertEquals(0, timer.readData(2).intValue());
        assertEquals(0, timer.readData(2).intValue());
        assertFalse("Mode 0 output stays low until loaded", timer.output(2));
        timer.writeData(2, 2); // Reset selects low byte then high byte.
        timer.writeData(2, 0);
        assertEquals("Reset lowers gate 2", 0, timer.advance(2, 2));
        timer.gate(2, true);
        assertEquals(0, timer.advance(2, 1));
        assertEquals(1, timer.advance(2, 1));
    }
}
