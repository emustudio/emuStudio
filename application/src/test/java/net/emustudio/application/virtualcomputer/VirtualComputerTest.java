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
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextNotFoundException;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static net.emustudio.application.virtualcomputer.TestPlugins.*;
import static org.junit.Assert.*;

public class VirtualComputerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final EmulationController controller = new EmulationController();
    private ComputerConfig config;

    @Before
    public void setUp() throws Exception {
        config = computer(folder.getRoot().toPath());
    }

    @After
    public void tearDown() {
        controller.close();
        config.close();
    }

    @Test
    public void testCreatesAndInitializesAllPlugins() throws Exception {
        try (VirtualComputer computer = VirtualComputer.create(config, apiFactory(controller), RunMode.GUI)) {
            computer.initialize();

            assertEquals(
                    List.of("compiler", "cpu", "memory", "terminal"),
                    computer.getPlugins().stream().map(p -> p.getConfig().getPluginId()).collect(Collectors.toList())
            );
            assertEquals(List.of(0L, 1L, 2L, 3L),
                    computer.getPlugins().stream().map(VirtualComputer.ComputerPlugin::getId).collect(Collectors.toList()));
            assertEquals("Test compiler", computer.getCompiler().orElseThrow().getDescriptor().getTitle());
            assertEquals("Test CPU", computer.getCPU().orElseThrow().getDescriptor().getTitle());
            assertEquals("Test memory", computer.getMemory().orElseThrow().getDescriptor().getTitle());
            assertEquals(1, computer.getDevices().size());

            assertTrue(computer.findContext(computer.getCPU().orElseThrow(), CPUContext.class).isPresent());
            assertTrue(computer.findContext(computer.getMemory().orElseThrow(), MemoryContext.class).isPresent());
            assertTrue(computer.findContext(computer.getDevices().get(0), DeviceContext.class).isPresent());
            assertTrue(computer.findContext(computer.getCPU().orElseThrow(), MemoryContext.class).isEmpty());
        }
    }

    @Test
    public void testPluginsAreConnectedByTheSchema() throws Exception {
        try (VirtualComputer computer = VirtualComputer.create(config, apiFactory(controller), RunMode.GUI)) {
            assertTrue(computer.isConnected(1, 2));
            assertTrue(computer.isConnected(2, 1));
            assertTrue(computer.isConnected(3, 1));
            assertFalse(computer.isConnected(3, 2));
        }
    }

    @Test
    public void testPluginOfOtherTypeIsRejected() {
        config.setCPU(plugin("cpu", PluginDescriptor.Type.CPU, MEMORY));

        InvalidPluginException e = assertThrows(
                InvalidPluginException.class, () -> VirtualComputer.create(config, apiFactory(controller), RunMode.GUI)
        );
        assertTrue(e.getMessage(), e.getMessage().contains("MEMORY"));
    }

    @Test
    public void testPluginWritesAreSavedOutsideAutomation() throws Exception {
        try (VirtualComputer computer = VirtualComputer.create(config, apiFactory(controller), RunMode.GUI)) {
            settingsOf(computer.getDevices().get(0)).set("port", 17L);
        }
        config.close();

        config = ComputerConfig.load(config.getPath());
        assertEquals(17, config.getDevices().get(0).getPluginSettings().<Number>get("port").intValue());
    }

    @Test
    public void testPluginWritesAreNotSavedInAutomation() throws Exception {
        String saved = Files.readString(config.getPath());

        try (VirtualComputer computer = VirtualComputer.create(config, apiFactory(controller), RunMode.CLI_AUTO)) {
            PluginSettings settings = settingsOf(computer.getDevices().get(0));
            settings.set("port", 17L);
            assertEquals(Optional.of(17L), settings.get("port", Long.class));
        }

        assertFalse(config.getDevices().get(0).getPluginSettings().contains("port"));
        assertEquals(saved, Files.readString(config.getPath()));
    }

    @Test
    public void testMissingConnectionFailsInitialization() throws Exception {
        config.setConnections(List.of(connection("terminal", "cpu")));

        try (VirtualComputer computer = VirtualComputer.create(config, apiFactory(controller), RunMode.GUI)) {
            PluginInitializationException e = assertThrows(PluginInitializationException.class, computer::initialize);
            assertTrue(e.getMessage(), e.getMessage().startsWith("Plugin Test CPU could not be initialized: "));
            assertTrue(e.getCause() instanceof ContextNotFoundException);
        }
    }

    @Test
    public void testInvalidConnectionIdIsRejected() {
        PluginConnection connection = connection("terminal", "cpu");
        connection.getConfig().set("to_port", "Bad id");
        config.setConnections(List.of(connection));

        InvalidPluginException e = assertThrows(
                InvalidPluginException.class, () -> VirtualComputer.create(config, apiFactory(controller), RunMode.GUI)
        );
        assertTrue(e.getMessage(), e.getMessage().contains("'Bad id'"));
    }

    @Test
    public void testTapeRolesDoNotDependOnTheOrderOfDevices() throws Exception {
        assertTapeRoles("RandomAccessMachineRAM.toml", Map.of(
                "storage", "ba7e7035-a074-4666-b3fc-d08ca55305f7",
                "input", "57389401-fdf7-4bcd-8a66-f936332273bf",
                "output", "c3d76043-bb08-4711-bb8c-14f908fa763b"
        ));
        assertTapeRoles("RandomAccessStoredProgramRASP.toml", Map.of(
                "input", "d3ddf28a-b865-41af-986f-bd1b2584a1bc",
                "output", "c6bbc8b5-fed7-4940-8d08-fb5ecd3f41bc"
        ));
    }

    private void assertTapeRoles(String file, Map<String, String> tapeOfRole) throws Exception {
        Path copy = folder.newFolder().toPath().resolve(file);
        Files.copy(Path.of("src/main/files/config", file), copy);
        try (ComputerConfig computer = ComputerConfig.load(copy)) {
            for (boolean reversed : new boolean[]{false, true}) {
                if (reversed) {
                    List<PluginConfig> devices = new ArrayList<>(computer.getDevices());
                    Collections.reverse(devices);
                    computer.setDevices(devices);
                }
                List<PluginConfig> plugins = VirtualComputer.pluginConfigs(computer);
                Wiring<Long> wiring = VirtualComputer.wiring(plugins, computer.getConnections());
                long cpu = plugins.indexOf(plugins.stream()
                        .filter(p -> p.getPluginType() == PluginDescriptor.Type.CPU).findFirst().orElseThrow());

                tapeOfRole.forEach((role, tape) -> assertEquals(
                        file + " " + role + (reversed ? " reversed" : ""),
                        List.of(tape),
                        wiring.resolve(cpu, role, (plugin, id) -> {
                            PluginConfig config = plugins.get(plugin.intValue());
                            boolean isTape = config.getPluginType() == PluginDescriptor.Type.DEVICE && id.equals("default");
                            return isTape ? List.of(config.getPluginId()) : List.of();
                        })
                ));
            }
        }
    }

    private static PluginSettings settingsOf(Plugin plugin) throws ReflectiveOperationException {
        Field field = AbstractPlugin.class.getDeclaredField("settings");
        field.setAccessible(true);
        return (PluginSettings) field.get(plugin);
    }
}
