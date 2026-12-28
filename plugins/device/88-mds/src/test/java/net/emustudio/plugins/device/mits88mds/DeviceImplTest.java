/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88mds;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class DeviceImplTest {

    @Test
    public void testTakenPortFailsInitializationAndDestroyFreesOnlyOwnPorts() throws Exception {
        Context8080 cpu = createMock(Context8080.class);
        expect(cpu.attachDevice(eq(0x08), anyObject())).andReturn(true);
        expect(cpu.attachDevice(eq(0x09), anyObject())).andReturn(false);
        cpu.detachDevice(0x08);
        ContextPool pool = createMock(ContextPool.class);
        expect(pool.getOrThrow(Context8080.class)).andReturn(cpu);
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool);
        replay(api, pool, cpu);

        DeviceImpl device = new DeviceImpl(0, api, new TestSettings());
        assertThrows(PluginInitializationException.class, device::initialize);
        device.destroy();
        verify(cpu, pool);
    }

    @Test
    public void testSavedImagesKeepTheirDrives() {
        TestSettings settings = new TestSettings();
        MdsSettings mdsSettings = new MdsSettings(settings);
        mdsSettings.setImage(0, Path.of("a.dsk"));
        mdsSettings.setImage(2, Path.of("c.dsk"));
        assertEquals(List.of(Path.of("a.dsk"), Path.of(""), Path.of("c.dsk")), settings.values.get(MdsSettings.IMAGES));

        mdsSettings.setImage(2, null);
        assertEquals(List.of(Path.of("a.dsk")), settings.values.get(MdsSettings.IMAGES));
    }
}
