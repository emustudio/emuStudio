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
import net.emustudio.emulib.application.plugins.ContextNotFoundException;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.List;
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
        try (VirtualComputer computer = VirtualComputer.create(config, apiFactory(controller), false)) {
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
        try (VirtualComputer computer = VirtualComputer.create(config, apiFactory(controller), false)) {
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
                InvalidPluginException.class, () -> VirtualComputer.create(config, apiFactory(controller), false)
        );
        assertTrue(e.getMessage(), e.getMessage().contains("MEMORY"));
    }

    @Test
    public void testMissingConnectionFailsInitialization() throws Exception {
        config.setConnections(List.of(connection("terminal", "cpu")));

        try (VirtualComputer computer = VirtualComputer.create(config, apiFactory(controller), false)) {
            assertThrows(ContextNotFoundException.class, computer::initialize);
        }
    }
}
