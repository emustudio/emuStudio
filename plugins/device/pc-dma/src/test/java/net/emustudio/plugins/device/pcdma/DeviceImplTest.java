/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdma;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import org.easymock.Capture;
import org.junit.Test;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class DeviceImplTest {
    @Test
    public void registeredDmaContextStartsMaskedAndResetClearsGuestRegisters() {
        long deviceId = 42L;
        ContextPool contextPool = createMock(ContextPool.class);
        Capture<DmaContext> registeredDma = newCapture();
        contextPool.register(eq(deviceId), capture(registeredDma), eq(DmaContext.class));
        ApplicationApi applicationApi = createMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool);
        replay(contextPool, applicationApi);

        DeviceImpl device = new DeviceImpl(deviceId, applicationApi, PluginSettings.UNAVAILABLE);
        DmaContext dma = registeredDma.getValue();
        verify(contextPool, applicationApi);
        for (int channel = 0; channel < 4; channel++) {
            assertFalse("Channels start masked", dma.isEnabled(channel));
        }

        dma.writeData(14, 0);
        dma.writeData(0, 0x34);
        device.reset();

        assertFalse(dma.isEnabled(0));
        assertEquals("Reset clears the address", 0, dma.readData(0).intValue());
        assertEquals(0, dma.readData(0).intValue());
    }
}
