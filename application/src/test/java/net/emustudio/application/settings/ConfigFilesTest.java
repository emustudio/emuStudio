/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.io.IoUtils;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class ConfigFilesTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @After
    public void restoreDefaultPaths() {
        Path currentDirectory = Path.of(System.getProperty("user.dir"));
        ConfigFiles.setBasePaths(currentDirectory, currentDirectory);
    }

    @Test
    public void configuredRootsResolveConfigsAndPluginsIndependently() throws Exception {
        Path configRoot = temporaryFolder.newFolder("settings").toPath();
        Path pluginsRoot = temporaryFolder.newFolder("plugins").toPath();
        Files.createDirectories(pluginsRoot.resolve("device"));
        Files.writeString(pluginsRoot.resolve("device/display.jar"), "");
        ConfigFiles.setBasePaths(configRoot, pluginsRoot);

        List<String> namesWithoutConfigDirectory = ConfigFiles.listConfigurationNames();
        List<String> names;
        try (ComputerConfig created = ConfigFiles.createConfiguration("Test computer")) {
            Path file = created.getPath();
            Files.writeString(file.resolveSibling(IoUtils.tempConfigFileName(file)), "name = 'Pending write'");
            Files.writeString(file.resolveSibling("invalid.conf"), "Invalid configuration");
            names = ConfigFiles.listConfigurationNames();
        }

        assertEquals(List.of(), namesWithoutConfigDirectory);
        assertEquals(List.of("Test computer"), names);
        assertEquals(pluginsRoot.resolve("device/display.jar").toAbsolutePath(),
                ConfigFiles.getAbsolutePluginPath("display.jar", PLUGIN_TYPE.DEVICE));
        assertEquals(List.of("display.jar"), ConfigFiles.listPluginFiles(PLUGIN_TYPE.DEVICE));
    }
}
