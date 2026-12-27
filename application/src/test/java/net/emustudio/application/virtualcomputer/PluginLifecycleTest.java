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

import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginInitializationException;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static net.emustudio.application.virtualcomputer.ProbePlugins.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;

public class PluginLifecycleTest {
    private static final List<String> CREATED = List.of("create compiler", "create cpu", "create memory", "create device");
    private static final List<String> DESTROYED = List.of("destroy device", "destroy cpu", "destroy memory", "destroy compiler");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ComputerConfig config;

    @Before
    public void setUp() throws Exception {
        ProbePlugins.clear();
        config = TestPlugins.computer(folder.getRoot().toPath());
    }

    @After
    public void tearDown() {
        config.close();
        ProbePlugins.clear();
    }

    @Test
    public void testPluginsAreCreatedThenInitializedThenDestroyed() throws Exception {
        try (VirtualComputer computer = create(RunMode.GUI)) {
            computer.initialize();
        }

        assertEquals(concat(
                CREATED,
                List.of("initialize compiler", "initialize memory", "initialize cpu", "initialize device"),
                DESTROYED
        ), EVENTS);
    }

    @Test
    public void testFailingConstructorDestroysPluginsCreatedBefore() {
        FAILING_CONSTRUCTORS.add("memory");

        InvalidPluginException e = assertThrows(InvalidPluginException.class, () -> create(RunMode.GUI));

        assertTrue(e.getMessage(), e.getMessage().startsWith("Plugin Probe Memory "));
        assertTrue(e.getMessage(), e.getMessage().endsWith(" could not be created: memory is broken"));
        assertEquals(List.of("create compiler", "create cpu", "create memory", "destroy cpu", "destroy compiler"), EVENTS);
    }

    @Test
    public void testFailingInitializationDestroysAllPlugins() throws Exception {
        FAILING_INITIALIZATIONS.add("cpu");

        List<String> expected = concat(
                CREATED, List.of("initialize compiler", "initialize memory", "initialize cpu"), DESTROYED
        );
        try (VirtualComputer computer = create(RunMode.GUI)) {
            PluginInitializationException e = assertThrows(PluginInitializationException.class, computer::initialize);

            assertEquals("Plugin Probe CPU could not be initialized: cpu is not connected", e.getMessage());
            assertEquals(expected, EVENTS);
        }
        assertEquals(expected, EVENTS);
    }

    @Test
    public void testAutomationIsRefusedBeforeInitialization() throws Exception {
        WITHOUT_AUTOMATION.add("memory");
        WITHOUT_AUTOMATION.add("device");

        try (VirtualComputer computer = create(RunMode.CLI_AUTO)) {
            PluginInitializationException e = assertThrows(PluginInitializationException.class, computer::initialize);

            assertEquals("Automation is not supported by: Probe Memory, Probe Device", e.getMessage());
            assertEquals(concat(CREATED, DESTROYED), EVENTS);
        }
    }

    @Test
    public void testAutomationSupportDoesNotMatterOutsideAutomation() throws Exception {
        WITHOUT_AUTOMATION.add("memory");

        try (VirtualComputer computer = create(RunMode.GUI)) {
            computer.initialize();
        }
        assertTrue(EVENTS.contains("initialize memory"));
    }

    private VirtualComputer create(RunMode runMode) throws InvalidPluginException {
        return VirtualComputer.create(
                config, (pluginId, descriptor, contextPool) -> mock(ApplicationApi.class), runMode, classes()
        );
    }

    @SafeVarargs
    private static List<String> concat(List<String>... parts) {
        return Arrays.stream(parts).flatMap(List::stream).collect(Collectors.toList());
    }
}
