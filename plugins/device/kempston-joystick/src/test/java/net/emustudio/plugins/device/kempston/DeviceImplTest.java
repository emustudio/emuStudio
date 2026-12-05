/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.zxspectrum.bus.ZxSpectrumBusImpl;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.emustudio.plugins.device.zxspectrum.ula.api.SpectrumInputAccessory;
import org.junit.Test;

import javax.swing.AbstractButton;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import java.awt.Window;
import java.awt.event.WindowFocusListener;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;

public class DeviceImplTest {
    @Test
    public void exposesJoystickControlsThroughTheBus() throws Exception {
        long pluginId = 1L;
        ZxSpectrumBus bus = new ZxSpectrumBusImpl();
        ContextPool contexts = mock(ContextPool.class);
        ApplicationApi application = mock(ApplicationApi.class);
        Window display = mock(Window.class);
        expect(application.getDialogs()).andReturn(null);
        expect(application.getGUI()).andReturn(null);
        expect(application.getContextPool()).andReturn(contexts);
        expect(contexts.get(pluginId, ZxSpectrumBus.class)).andReturn(bus);
        display.addWindowFocusListener(anyObject(WindowFocusListener.class));
        replay(application, contexts, display);

        DeviceImpl plugin = new DeviceImpl(pluginId, application, PluginSettings.UNAVAILABLE);
        try {
            plugin.initialize();
            SpectrumInputAccessory accessory = bus.findAttachedDevice(SpectrumInputAccessory.class).orElseThrow();
            SwingUtilities.invokeAndWait(() -> {
                JToolBar toolbar = new JToolBar();
                accessory.addControls(display, toolbar, () -> {});

                assertEquals(List.of("Kempston", "Bind keys…"), Arrays.stream(toolbar.getComponents())
                        .filter(AbstractButton.class::isInstance)
                        .map(AbstractButton.class::cast)
                        .map(AbstractButton::getText)
                        .collect(Collectors.toList()));
            });
        } finally {
            plugin.destroy();
        }
        verify(application, contexts, display);
    }
}
