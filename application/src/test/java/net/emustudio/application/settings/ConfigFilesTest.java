/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static net.emustudio.application.settings.ConfigFiles.loadConfigurations;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ConfigFilesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testInvalidConfigsAreIgnored() throws IOException, URISyntaxException {
        ClassLoader classLoader = getClass().getClassLoader();
        Path configDir = Path.of(Objects.requireNonNull(classLoader.getResource(".")).toURI());
        assertTrue(loadConfigurations(configDir).isEmpty());
    }

    @Test
    public void testLoadConfigurationWithInvalidIndexIsEmpty() throws IOException {
        assertTrue(ConfigFiles.loadConfiguration(Integer.MAX_VALUE).isEmpty());
        assertTrue(ConfigFiles.loadConfiguration(-1).isEmpty());
    }

    @Test
    public void testConfigurationsAndPluginsHaveOwnBaseDirectories() throws IOException {
        Path config = folder.getRoot().toPath().resolve("my/configs");
        Path plugins = folder.getRoot().toPath().resolve("plugins");
        ConfigFiles.setBasePaths(config, plugins);
        try {
            ConfigFiles.createConfiguration("Altair").close();

            assertTrue(Files.exists(config.resolve("config").resolve("Altair.toml")));
            assertEquals(List.of("Altair"), ConfigFiles.listConfigurationNames());
            assertEquals(
                    plugins.resolve("cpu").resolve("8080-cpu.jar"),
                    ConfigFiles.getAbsolutePluginPath("8080-cpu.jar", PluginDescriptor.Type.CPU)
            );
        } finally {
            ConfigFiles.setBasePaths(ConfigFiles.getDefaultBasePath(), ConfigFiles.getDefaultBasePath());
        }
    }

    @Test
    public void testNamesWithSameFileNameGetDifferentFiles() throws IOException {
        Path configDir = folder.newFolder("config").toPath();
        ComputerConfig first = ConfigFiles.createConfiguration(configDir, "SSEM (Baby)");
        ComputerConfig second = ConfigFiles.createConfiguration(configDir, "SSEM Baby");

        assertEquals(List.of("SSEM (Baby)", "SSEM Baby"), names());

        ConfigFiles.removeConfiguration(second);
        assertTrue(Files.exists(first.getPath()));
        assertEquals(List.of("SSEM (Baby)"), names());
    }

    @Test
    public void testRenameToNameWithSameFileNameKeepsFile() throws IOException {
        Path configDir = folder.newFolder("config").toPath();
        ComputerConfig computer = ConfigFiles.createConfiguration(configDir, "SSEM (Baby)");

        ConfigFiles.renameConfiguration(computer, "SSEM Baby");

        assertEquals(List.of("SSEM Baby"), names());
        assertTrue(Files.exists(computer.getPath()));
    }

    @Test
    public void testRenameToNameWithFileOfAnotherComputerKeepsBoth() throws IOException {
        Path configDir = folder.newFolder("config").toPath();
        ComputerConfig other = ConfigFiles.createConfiguration(configDir, "SSEM (Baby)");
        ComputerConfig computer = ConfigFiles.createConfiguration(configDir, "Altair");

        ConfigFiles.renameConfiguration(computer, "SSEM Baby");

        assertEquals(List.of("SSEM (Baby)", "SSEM Baby"), names());
        assertTrue(Files.exists(other.getPath()));
        assertFalse(Files.exists(computer.getPath()));
    }

    @Test
    public void testRenameKeepsDescriptionAndDocumentation() throws IOException {
        Path configDir = folder.newFolder("config").toPath();
        ComputerConfig computer = ConfigFiles.createConfiguration(configDir, "Altair");
        computer.getConfig().set("description", "Famous computer");
        computer.getConfig().set("documentationUrl", "https://www.emustudio.net/");

        ConfigFiles.renameConfiguration(computer, "Altair 8800");

        ComputerConfig renamed = loadConfigurations(folder.getRoot().toPath()).get(0);
        assertEquals("Altair 8800", renamed.getName());
        assertEquals("Famous computer", renamed.getDescription().orElseThrow());
        assertEquals("https://www.emustudio.net/", renamed.getDocumentationUrl().orElseThrow().toString());
    }

    @Test
    public void testDebuggerStateFollowsItsComputer() throws IOException {
        Path configDir = folder.newFolder("config").toPath();
        ComputerConfig computer = ConfigFiles.createConfiguration(configDir, "Altair");
        Path state = ConfigFiles.getDebuggerStatePath(computer);
        Files.createDirectories(state.getParent());
        Files.writeString(state, "breakpoints = [1]");

        ConfigFiles.renameConfiguration(computer, "IMSAI");

        ComputerConfig renamed = loadConfigurations(folder.getRoot().toPath()).get(0);
        Path renamedState = ConfigFiles.getDebuggerStatePath(renamed);
        assertFalse(Files.exists(state));
        assertEquals("breakpoints = [1]", Files.readString(renamedState));
        assertEquals(List.of("IMSAI"), names());

        ConfigFiles.removeConfiguration(renamed);
        assertFalse(Files.exists(renamedState));
    }

    private List<String> names() throws IOException {
        return loadConfigurations(folder.getRoot().toPath()).stream().map(ComputerConfig::getName)
                .collect(Collectors.toList());
    }
}
