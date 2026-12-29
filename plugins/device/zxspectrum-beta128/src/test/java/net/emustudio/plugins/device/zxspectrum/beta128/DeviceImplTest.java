/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertFalse;

public class DeviceImplTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void withoutRomInterfaceIsNotConnected() throws Exception {
        ZxSpectrumBus bus = createMock(ZxSpectrumBus.class);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.getOrThrow(ZxSpectrumBus.class)).andStubReturn(bus);
        Dialogs dialogs = createMock(Dialogs.class);
        dialogs.showError(contains("missing.rom"), anyString());
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andStubReturn(pool);
        expect(api.getRunMode()).andStubReturn(RunMode.GUI);
        expect(api.getDialogs()).andStubReturn(dialogs);
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getPath(DeviceImpl.ROM_FILE))
                .andStubReturn(Optional.of(folder.getRoot().toPath().resolve("missing.rom")));
        replay(bus, pool, dialogs, api, settings);

        DeviceImpl device = new DeviceImpl(0, api, settings);
        device.initialize();
        device.reset();

        assertFalse(device.isGuiSupported());
        device.destroy();
        verify(bus, dialogs);
    }
}
