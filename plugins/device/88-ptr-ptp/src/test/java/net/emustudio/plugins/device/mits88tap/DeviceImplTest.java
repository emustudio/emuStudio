/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import org.easymock.Capture;
import org.junit.Test;

import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    @Test
    public void noGuiModeNeverReadsStartupPreferenceOrRequestsUiServices() throws Exception {
        checkPorts(true, Optional.empty(), Optional.empty(), 0x12, 0x13, true);
    }

    @Test
    public void defaultStartupLeavesGuiClosedAndEnablesSettings() throws Exception {
        checkPorts(false, Optional.empty(), Optional.empty(), 0x12, 0x13, true);
    }

    @Test
    public void configuredPortsAreUsedForIoAndReleasedOnDestroy() throws Exception {
        checkPorts(true, Optional.of(0x20), Optional.of(0x7F), 0x20, 0x7F, true);
    }

    @Test
    public void omittedStatusPortUsesItsOwnDefault() throws Exception {
        checkPorts(true, Optional.empty(), Optional.of(0x7F), 0x12, 0x7F, true);
    }

    @Test
    public void dataPortConflictReleasesOnlyTheAttachedStatusPort() throws Exception {
        checkPorts(true, Optional.of(0x20), Optional.of(0x7F), 0x20, 0x7F, false);
    }

    private void checkPorts(boolean noGui, Optional<Integer> statusSetting, Optional<Integer> dataSetting,
                            int status, int data, boolean dataAvailable)
            throws Exception {
        PluginSettings settings = createStrictMock(PluginSettings.class);
        expect(settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI)).andReturn(Optional.of(noGui));
        expect(settings.getInt("statusPort")).andReturn(statusSetting);
        expect(settings.getInt("dataPort")).andReturn(dataSetting);
        if (!noGui && dataAvailable) {
            expect(settings.getBoolean("showGuiAtStartup")).andReturn(Optional.of(false));
        }
        Context8080 cpu = createStrictMock(Context8080.class);
        Capture<DeviceContext<Integer, Integer>> tape = newCapture();
        expect(cpu.attachDevice(eq(status), capture(tape))).andReturn(true);
        expect(cpu.attachDevice(eq(data), anyObject())).andAnswer(() -> {
            assertSame(tape.getValue(), getCurrentArgument(1));
            return dataAvailable;
        });
        cpu.detachDevice(eq(status), anyObject());
        if (dataAvailable) {
            cpu.detachDevice(eq(data), anyObject());
        }
        ContextPool pool = createStrictMock(ContextPool.class);
        pool.register(eq(0L), anyObject(PaperTapeContext.class), eq(PaperTapeContext.class));
        expect(pool.get(0, Context8080.class)).andReturn(cpu);
        ApplicationApi api = createStrictMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).times(2);
        replay(settings, cpu, pool, api);
        DeviceImpl device = new DeviceImpl(0, api, settings);
        if (dataAvailable) {
            device.initialize();
            assertEquals(2, tape.getValue().readData(status).intValue());
            assertEquals(0, tape.getValue().readData(data).intValue());
            if (status != 0x13 && data != 0x13) {
                assertEquals(0xFF, tape.getValue().readData(0x13).intValue() & 0xFF);
            }
        } else {
            PluginInitializationException error = assertThrows(PluginInitializationException.class, device::initialize);
            assertEquals("PTR/PTP cannot attach to CPU data port 7Fh", error.getMessage());
        }
        assertEquals(!noGui, device.isGuiSupported());
        assertEquals(!noGui, device.isShowSettingsSupported());
        if (noGui) {
            device.showGUI(null);
            device.showSettings(null);
        }
        device.destroy();
        verify(settings, cpu, pool, api);
    }
}
