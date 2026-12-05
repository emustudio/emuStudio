/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.device.zxspectrum.bus.ZxSpectrumBusImpl;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.emustudio.plugins.device.zxspectrum.ula.gui.DisplayWindow;
import org.junit.Test;

import javax.swing.AbstractButton;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.awt.event.WindowListener;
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
        DisplayWindow display = mock(DisplayWindow.class);
        expect(application.getDialogs()).andReturn(null);
        expect(application.getGUI()).andReturn(null);
        expect(application.getContextPool()).andReturn(contexts);
        expect(contexts.get(pluginId, ZxSpectrumBus.class)).andReturn(bus);
        replay(application, contexts);

        DeviceImpl plugin = new DeviceImpl(pluginId, application, PluginSettings.UNAVAILABLE);
        try {
            plugin.initialize();
            WindowListener listener = bus.findAttachedDevice(WindowListener.class).orElseThrow();
            SwingUtilities.invokeAndWait(() -> {
                JToolBar toolbar = new JToolBar();
                expect(display.getToolbar()).andReturn(toolbar);
                display.setKeyInterceptor(anyObject());
                display.addWindowFocusListener(anyObject(WindowFocusListener.class));
                replay(display);
                listener.windowOpened(new WindowEvent(mock(Window.class), WindowEvent.WINDOW_OPENED));
                listener.windowOpened(new WindowEvent(display, WindowEvent.WINDOW_OPENED));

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
