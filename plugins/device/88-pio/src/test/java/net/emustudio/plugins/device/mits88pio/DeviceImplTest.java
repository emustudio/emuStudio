/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88pio.api.PioContext;
import org.easymock.Capture;
import org.junit.Test;

import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    private static void emptyByDefault(PluginSettings settings) {
        expect(settings.getString(anyString())).andReturn(Optional.empty()).anyTimes();
        expect(settings.getInt(anyString())).andReturn(Optional.empty()).anyTimes();
        expect(settings.getBoolean(anyString())).andReturn(Optional.empty()).anyTimes();
    }

    @Test
    public void originalBoardUsesConnectedContextToString() throws Exception {
        assertOriginalIdentity(new ByteDevice());
    }

    @Test
    public void originalBoardWithoutAConnectedContextShowsUnknown() throws Exception {
        assertOriginalIdentity(null);
    }

    private void assertOriginalIdentity(DeviceContext<Byte, Byte> connected) throws Exception {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString("boardType")).andReturn(Optional.of("88-PIO"));
        expect(settings.getInt("basePort")).andReturn(Optional.of(4));
        expect(settings.getInt("interruptVector")).andReturn(Optional.of(7));
        emptyByDefault(settings);
        Context8080 cpu = createNiceMock(Context8080.class);
        expect(cpu.attachDevice(anyInt(), anyObject())).andReturn(true).times(2);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(0, Context8080.class)).andReturn(cpu);
        if (connected == null) {
            expect(pool.getDevice(0, Byte.class, Byte.class)).andThrow(new ContextNotFoundException("No peripheral"));
        } else {
            expect(pool.getDevice(0, Byte.class, Byte.class)).andReturn(connected);
        }
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(settings, cpu, pool, api);
        DeviceImpl device = new DeviceImpl(0, api, settings);
        device.initialize();
        assertSame(connected, device.getAttachedDevice());
        device.destroy();
        assertNull(device.getAttachedDevice());
        verify(settings, cpu, pool);
    }

    @Test
    public void fourPioIdentityFollowsActualAttachmentAndDetachment() throws Exception {
        ContextPool pool = createMock(ContextPool.class);
        Capture<PioContext> registered = newCapture();
        pool.register(eq(0L), capture(registered), eq(PioContext.class));
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(pool, api);
        DeviceImpl device = new DeviceImpl(0, api, PluginSettings.UNAVAILABLE);
        assertNull(device.getAttachedDevice());
        Peripheral peripheral = new Peripheral();
        PioContext board = registered.getValue();
        board.attachPeripheral(peripheral);
        assertSame(peripheral, device.getAttachedDevice());
        board.detachPeripheral(new Peripheral());
        assertSame(peripheral, device.getAttachedDevice());
        board.detachPeripheral(peripheral);
        assertNull(device.getAttachedDevice());
        device.destroy();
        verify(pool);
    }

    @Test
    public void statusAndSettingsAreSupportedTogether() {
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(api, pool);
        DeviceImpl device = new DeviceImpl(0, api, PluginSettings.UNAVAILABLE);
        assertTrue(device.isGuiSupported());
        assertTrue(device.isShowSettingsSupported());
        device.destroy();
    }

    @Test
    public void noGuiModeNeverRequestsUiServices() {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString("boardType")).andReturn(Optional.of("88-4PIO"));
        expect(settings.getInt("basePort")).andReturn(Optional.of(0xA0));
        expect(settings.getInt("piaCount")).andReturn(Optional.of(2));
        expect(settings.getInt("interruptVector")).andReturn(Optional.of(7));
        expect(settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI)).andReturn(Optional.of(true));
        ApplicationApi api = createStrictMock(ApplicationApi.class);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(api.getContextPool()).andReturn(pool);
        replay(api, pool, settings);
        DeviceImpl device = new DeviceImpl(0, api, settings);
        assertFalse(device.isGuiSupported());
        assertFalse(device.isShowSettingsSupported());
        device.showGUI(null);
        device.showSettings(null);
        device.destroy();
        verify(api, settings);
    }

    @Test
    public void originalBoardUsesTwoPortsAndConfiguredRestartVector() throws Exception {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString("boardType")).andReturn(Optional.of("88-PIO"));
        expect(settings.getInt("basePort")).andReturn(Optional.of(4));
        expect(settings.getInt("interruptVector")).andReturn(Optional.of(3));
        emptyByDefault(settings);
        Context8080 cpu = createStrictMock(Context8080.class);
        Capture<DeviceContext<Integer, Integer>> ports = newCapture();
        expect(cpu.attachDevice(eq(4), capture(ports))).andReturn(true);
        expect(cpu.attachDevice(eq(5), anyObject())).andReturn(true);
        expect(cpu.isInterruptSupported()).andReturn(true);
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xDF}));
        cpu.detachDevice(5);
        cpu.detachDevice(4);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(0, Context8080.class)).andReturn(cpu);
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(settings, cpu, pool, api);
        DeviceImpl device = new DeviceImpl(0, api, settings);
        device.initialize();
        ports.getValue().writeData(4, 2);
        ((PioUnit) ports.getValue()).strobeInput(42);
        device.destroy();
        verify(settings, cpu);
    }

    @Test
    public void attachFailureNeverDetachesConflictingPortOrUnownedPorts() throws Exception {
        for (int conflict = 0; conflict < 8; conflict++) {
            Context8080 cpu = createStrictMock(Context8080.class);
            for (int port = 0; port < conflict; port++) {
                expect(cpu.attachDevice(eq(0xA0 + port), anyObject())).andReturn(true);
            }
            expect(cpu.attachDevice(eq(0xA0 + conflict), anyObject())).andReturn(false);
            for (int port = conflict - 1; port >= 0; port--) {
                cpu.detachDevice(0xA0 + port);
            }
            ContextPool pool = createNiceMock(ContextPool.class);
            expect(pool.get(0, Context8080.class)).andReturn(cpu);
            ApplicationApi api = createNiceMock(ApplicationApi.class);
            expect(api.getContextPool()).andReturn(pool).anyTimes();
            replay(cpu, pool, api);
            DeviceImpl device = new DeviceImpl(0, api, PluginSettings.UNAVAILABLE);
            try {
                device.initialize();
                fail("Conflict must fail initialization");
            } catch (PluginInitializationException expected) {
            }
            device.destroy();
            verify(cpu);
        }
    }

    @Test
    public void destroyDetachesEachOwnedPortOnce() throws Exception {
        Context8080 cpu = createStrictMock(Context8080.class);
        for (int port = 0xA0; port <= 0xA7; port++) {
            expect(cpu.attachDevice(eq(port), anyObject())).andReturn(true);
        }
        for (int port = 0xA7; port >= 0xA0; port--) {
            cpu.detachDevice(port);
        }
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(0, Context8080.class)).andReturn(cpu);
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(cpu, pool, api);
        DeviceImpl device = new DeviceImpl(0, api, PluginSettings.UNAVAILABLE);
        device.initialize();
        device.destroy();
        device.destroy();
        verify(cpu);
    }

    private static class ByteDevice implements DeviceContext<Byte, Byte> {
        @Override
        public Class<Byte> getReadType() {
            return Byte.class;
        }

        @Override
        public Class<Byte> getWriteType() {
            return Byte.class;
        }

        @Override
        public Byte readData(int address) {
            return (byte) 0;
        }

        @Override
        public void writeData(int address, Byte data) {
        }

        @Override
        public String getName() {
            return "Byte peripheral";
        }
    }

    private static class Peripheral implements PioContext.Peripheral {
        @Override
        public void outputChanged(int channel, int data, int mask) {
        }

        @Override
        public void controlOutputChanged(int channel, boolean high) {
        }

        @Override
        public void reset() {
        }

        @Override
        public String getName() {
            return "Pin peripheral";
        }
    }
}
