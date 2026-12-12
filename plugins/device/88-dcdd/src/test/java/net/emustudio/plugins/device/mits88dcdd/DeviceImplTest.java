/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertNotEquals;

public class DeviceImplTest {
    private DeviceImpl device;

    @Before
    public void setup() throws PluginInitializationException {
        device = createDevice();
        device.initialize();
    }

    private DeviceImpl createDevice() throws PluginInitializationException {
        Context8080 cpu = mock(Context8080.class);
        expect(cpu.attachDevice(anyInt(), anyObject())).andReturn(true).anyTimes();
        cpu.detachDevice(anyInt());
        expectLastCall().anyTimes();
        replay(cpu);

        ContextPool contextPool = createNiceMock(ContextPool.class);
        expect(contextPool.get(0, Context8080.class)).andReturn(cpu).once();
        expect(contextPool.getCompiler(0, ByteCode.class)).andThrow(new ContextNotFoundException("No compiler")).once();
        replay(contextPool);
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        expect(applicationApi.getDialogs()).andReturn(mock(Dialogs.class)).once();
        replay(applicationApi);

        return new DeviceImpl(0, applicationApi, PluginSettings.UNAVAILABLE);
    }

    @After
    public void tearDown() {
        device.destroy();
    }

    @Test
    public void testDestroyBeforeInitialize() throws PluginInitializationException {
        createDevice().destroy();
    }

    @Test
    public void testVersionIsKnown() {
        assertNotEquals("(unknown)", device.getPluginDescriptor().version());
    }

    @Test
    public void testCopyrightIsKnown() {
        assertNotEquals("(unknown)", device.getPluginDescriptor().copyright());
    }
}
