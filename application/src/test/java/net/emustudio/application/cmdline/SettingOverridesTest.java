/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.automation.AutomationException;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.application.virtualcomputer.TestPlugins;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class SettingOverridesTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path file;

    @Before
    public void setUp() throws Exception {
        file = folder.getRoot().toPath().resolve("computer.toml");
        try (ComputerConfig config = ComputerConfig.create("Test", file)) {
            config.setCompiler(plugin("asm", "as", PluginDescriptor.Type.COMPILER));
            config.setDevices(List.of(
                    plugin("id0", "tape v1.2", PluginDescriptor.Type.DEVICE),
                    plugin("id1", "disk", PluginDescriptor.Type.DEVICE),
                    plugin("id2", "disk", PluginDescriptor.Type.DEVICE)
            ));
        }
    }

    @Test
    public void testOverridesAreUsedButNotSaved() throws Exception {
        String before = Files.readString(file);

        try (ComputerConfig config = apply(
                "compiler.count=1", "compiler.count=2", "device:tape v1.2.text=\"a.b=c\"", "device:1.flag=true",
                "device:id2.items=[\"x\", \"y\"]"
        )) {
            assertEquals(2, config.getCompiler().orElseThrow().getPluginSettings().getInt("count"));
            List<PluginConfig> devices = config.getDevices();
            assertEquals("a.b=c", devices.get(0).getPluginSettings().get("text"));
            assertEquals(true, devices.get(1).getPluginSettings().get("flag"));
            assertEquals(List.of("x", "y"), devices.get(2).getPluginSettings().get("items"));
        }
        assertEquals(before, Files.readString(file));
    }

    @Test
    public void testInvalidOverridesAreRefused() {
        for (String override : List.of(
                "compiler", "compiler=1", "compiler.=1", ".count=1", "compiler.count", // format
                "compiler.count=", "compiler.text=bare", "compiler.count=1\nflag=true", // literal
                "compiler.unknown=1", "compiler.count=true", // declaration
                "cpu.count=1", "bogus.count=1", "device:3.count=1", "device:nope.count=1", "device:disk.count=1" // target
        )) {
            assertThrows(override, AutomationException.class, () -> apply(override));
        }
    }

    private ComputerConfig apply(String... overrides) throws Exception {
        return SettingOverrides.apply(ComputerConfig.load(file), List.of(overrides));
    }

    private PluginConfig plugin(String id, String name, PluginDescriptor.Type type) throws Exception {
        Path jar = TestPlugins.writeJar(folder.getRoot().toPath().resolve(id + ".jar"), String.join("\n",
                "type: " + type.name().toLowerCase(),
                "pluginClass: some.Plugin",
                "title: " + name,
                "version: '1'",
                (type == PluginDescriptor.Type.DEVICE) ? "category: other" : "",
                "settings:",
                "  - {name: count, label: Count, type: integer}",
                "  - {name: flag, label: Flag, type: boolean}",
                "  - {name: text, label: Text, type: string}",
                "  - {name: items, label: Items, type: list, itemType: string}"
        ), null);
        return PluginConfig.create(id, type, name, jar.toString(), SchemaPoint.of(0, 0), Config.inMemory());
    }
}
