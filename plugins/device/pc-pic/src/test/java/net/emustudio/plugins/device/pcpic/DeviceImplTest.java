/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.easymock.Capture;
import org.junit.Test;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;

public class DeviceImplTest {
    @Test
    public void registeredPicContextDeliversDefaultVectorsAfterInitializeAndReset() {
        long deviceId = 42L;
        ContextPool contextPool = createMock(ContextPool.class);
        Capture<PicContext> registeredPic = newCapture();
        contextPool.register(eq(deviceId), capture(registeredPic), eq(PicContext.class));
        ApplicationApi applicationApi = createMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool);
        replay(contextPool, applicationApi);

        // The virtual computer obtains the controller from the context pool.
        DeviceImpl device = new DeviceImpl(deviceId, applicationApi, PluginSettings.UNAVAILABLE);
        device.initialize();
        PicContext pic = registeredPic.getValue();
        pic.raise(2);
        int initialVector = pic.acknowledge();

        verify(contextPool, applicationApi);
        assertEquals(0x0a, initialVector);

        // The guest reprograms the PIC and leaves an interrupt masked at reset.
        pic.writeData(0, 0x12); // Single controller without ICW4.
        pic.writeData(1, 0x30); // Remap the vector base to 30h.
        pic.writeData(1, 0x04); // Mask IRQ2.
        pic.raise(2);

        device.reset();
        int vectorFromOldRequest = pic.acknowledge();
        pic.raise(2);
        int vectorFromNewRequest = pic.acknowledge();

        assertEquals("The old IRQ2 request was cleared", -1, vectorFromOldRequest);
        assertEquals("The registered context uses the default mask and vector base after reset", 0x0a, vectorFromNewRequest);
    }
}
