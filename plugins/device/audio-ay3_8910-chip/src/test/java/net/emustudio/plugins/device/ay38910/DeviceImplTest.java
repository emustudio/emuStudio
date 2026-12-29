/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DeviceImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final Map<Integer, DeviceContext<Byte>> ports = new HashMap<>();

    @Test
    public void testPortsFollowTheModel() throws Exception {
        PluginSettings settings = createSettings(Map.of());
        assertTrue(PortWiring.load(settings, ModelProfile.ZX_SPECTRUM_48K).isRead(0xC001));
        assertFalse(PortWiring.load(settings, ModelProfile.ZX_SPECTRUM_128K).isRead(0xBFFD));
        assertTrue(PortWiring.load(settings, ModelProfile.ZX_SPECTRUM_PLUS_3).isRead(0xBFFD));
        assertTrue(PortWiring.load(settings, ModelProfile.TIMEX_TC2048).isRead(0x12F6));
    }

    @Test
    public void testCustomPorts() throws Exception {
        PortWiring wiring = loadWiring(Map.of(
                "port_wiring", "custom", "select_port", 0xC101, "data_port", 0x8103,
                "read_ports", List.of(0xD105L, 0xD107L), "port_mask", 0xFFF7));
        assertTrue(wiring.isSelect(0xC109));
        assertTrue(wiring.isData(0x810B));
        assertTrue(wiring.isRead(0xD10D));
        assertTrue(wiring.isRead(0xD10F));
        assertFalse(wiring.isRead(0xC001));
        assertTrue(wiring.usesLowByte(0x0D));
        assertFalse(wiring.usesLowByte(0xFD));
    }

    @Test
    public void testPortsAreIgnoredIfWiringIsNotCustom() throws Exception {
        PortWiring wiring = loadWiring(Map.of("port_wiring", "timex", "select_port", 0xFFFD, "data_port", 0xFFFD));
        assertTrue(wiring.isSelect(0xF5));
        assertTrue(wiring.isData(0xF6));
        assertFalse(wiring.isSelect(0xFFFD));
    }

    @Test
    public void testInvalidSettingsAreReported() {
        assertInvalid("port_mask", Map.of("port_wiring", "custom", "port_mask", 0xFF));
        assertInvalid("port_wiring", Map.of("port_wiring", "nothing"));
        DeviceImpl device = createDevice(Map.of("io_port_a_input", 256));
        String message = assertThrows(PluginInitializationException.class, device::initialize).getMessage();
        assertTrue(message, message.contains("io_port_a_input"));
    }

    @Test
    public void testAttachesToAllAliasesAndWritesSoundToFile() throws Exception {
        Path file = folder.getRoot().toPath().resolve("sound.wav");
        DeviceImpl device = createDevice(Map.of("audio_file", file));
        device.initialize();
        assertEquals("Bit 1 of the port must be 0", 128, ports.size());
        assertFalse(ports.containsKey(0x1F));

        Ay38910Chip chip = (Ay38910Chip) ports.get(0xFD);
        chip.write(0xFFFD, (byte) 8);
        chip.write(0xBFFD, (byte) 15);
        chip.passedCycles(3_500_000);
        device.destroy();
        assertTrue(ports.isEmpty());
        assertEquals(44 + 48_000 * 4, Files.size(file), 8);
    }

    private void assertInvalid(String setting, Map<String, Object> values) {
        String message = assertThrows(PluginInitializationException.class, () -> loadWiring(values)).getMessage();
        assertTrue(message, message.startsWith(setting));
    }

    private static PortWiring loadWiring(Map<String, Object> values) throws PluginInitializationException {
        return PortWiring.load(createSettings(values), ModelProfile.ZX_SPECTRUM_48K);
    }

    private static PluginSettings createSettings(Map<String, Object> values) {
        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getString(anyString())).andAnswer(() -> find(values)).anyTimes();
        expect(settings.getInt(anyString())).andAnswer(() -> find(values)).anyTimes();
        expect(settings.getPath(anyString())).andAnswer(() -> find(values)).anyTimes();
        expect(settings.getList(anyString(), eq(Long.class))).andAnswer(() -> find(values)).anyTimes();
        replay(settings);
        return settings;
    }

    @SuppressWarnings("unchecked")
    private static <T> Optional<T> find(Map<String, Object> values) {
        return Optional.ofNullable((T) values.get((String) getCurrentArgument(0)));
    }

    private DeviceImpl createDevice(Map<String, Object> settings) {
        ZxSpectrumBus bus = createNiceMock(ZxSpectrumBus.class);
        expect(bus.getProfile()).andReturn(ModelProfile.ZX_SPECTRUM_48K).anyTimes();
        expect(bus.attachDevice(anyInt(), anyObject())).andAnswer(() -> {
            ports.put(getCurrentArgument(0), getCurrentArgument(1));
            return true;
        }).anyTimes();
        bus.detachDevice(anyInt(), anyObject());
        expectLastCall().andAnswer(() -> ports.remove((Integer) getCurrentArgument(0))).anyTimes();
        expect(bus.getTargetFrequencyKHz()).andReturn(3500.0).anyTimes();
        ContextPool contextPool = createNiceMock(ContextPool.class);
        try {
            expect(contextPool.getOrThrow(ZxSpectrumBus.class)).andReturn(bus).anyTimes();
        } catch (PluginInitializationException e) {
            throw new AssertionError(e);
        }
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        expect(applicationApi.getRunMode()).andReturn(RunMode.CLI_AUTO).anyTimes();
        replay(bus, contextPool, applicationApi);
        return new DeviceImpl(1, applicationApi, createSettings(settings));
    }
}
