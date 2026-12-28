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
package net.emustudio.plugins.device.ssem.display;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.Console;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Window;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private MemoryStub memory;
    private ContextPool pool;

    @Before
    public void setUp() throws Exception {
        memory = new MemoryStub();
        pool = createMock(ContextPool.class);
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(memory).anyTimes();
        replay(pool);
    }

    private ApplicationApi createApi(RunMode runMode, MachineControl control, Console console, GUI gui) {
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        expect(api.getRunMode()).andReturn(runMode).anyTimes();
        expect(api.getMachineControl()).andReturn(control).anyTimes();
        expect(api.getConsole()).andReturn(console).anyTimes();
        expect(api.getGUI()).andReturn(gui).anyTimes();
        replay(api);
        return api;
    }

    private DeviceImpl createDevice(ApplicationApi api) {
        return new DeviceImpl(0L, api, createNiceMock(PluginSettings.class));
    }

    @Test
    public void testVersionIsFromTheBuild() {
        DeviceImpl device = createDevice(createApi(RunMode.GUI, null, null, null));
        assertFalse(device.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testAutomationWithoutGuiPrintsPictureWhenStopped() throws Exception {
        Capture<RunStateListener> listener = newCapture();
        MachineControl control = createMock(MachineControl.class);
        control.addRunStateListener(capture(listener));
        expectLastCall().once();
        replay(control);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Console console = createMock(Console.class);
        expect(console.out()).andReturn(out).anyTimes();
        replay(console);

        createDevice(createApi(RunMode.CLI_AUTO, control, console, null)).initialize();
        verify(control);

        memory.writeLine(0, 1);
        listener.getValue().runStateChanged(CPU.RunState.STATE_STOPPED_BREAK);
        assertEquals("", out.toString(StandardCharsets.UTF_8));

        listener.getValue().runStateChanged(CPU.RunState.STATE_RUNNING);
        listener.getValue().runStateChanged(CPU.RunState.STATE_STOPPED_NORMAL);
        String[] lines = out.toString(StandardCharsets.UTF_8).split("\n");
        assertEquals(32, lines.length);
        assertEquals("00 #...............................", lines[0]);
    }

    @Test
    public void testGuiDoesNotPrint() throws Exception {
        MachineControl control = createMock(MachineControl.class);
        replay(control);

        createDevice(createApi(RunMode.GUI, control, null, null)).initialize();

        verify(control);
    }

    @Test
    public void testWindowShowsMemoryAndFollowsChanges() throws Exception {
        ScreenStub screen = new ScreenStub(Crt.COLUMNS, Crt.ROWS);
        Window window = createMock(Window.class);
        expect(window.textScreen(Crt.COLUMNS, Crt.ROWS)).andReturn(screen).once();
        window.show();
        expectLastCall().times(2);
        replay(window);
        GUI gui = createMock(GUI.class);
        expect(gui.window("SSEM CRT display")).andReturn(window).once();
        replay(gui);
        memory.writeLine(0, 1);

        DeviceImpl device = createDevice(createApi(RunMode.GUI, null, null, gui));
        device.initialize();
        device.showGUI();
        memory.writeLine(1, 1);
        device.showGUI();

        verify(window, gui);
        assertEquals(Crt.COLOR_ON, screen.attributes[0][0].getForeground());
        assertEquals(Crt.COLOR_ON, screen.attributes[0][0].getBackground());
    }
}
