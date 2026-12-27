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
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.P;
import net.emustudio.application.gui.schema.elements.Element;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.*;
import java.util.List;

import static net.emustudio.application.settings.PluginSettingsImplTest.DESCRIPTOR;
import static org.junit.Assert.assertEquals;

public class SchemaTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final AppSettings appSettings = new AppSettings(Config.inMemory(), RunMode.GUI);
    private ComputerConfig config;

    @Before
    public void setUp() throws Exception {
        config = ComputerConfig.create("Test", folder.getRoot().toPath().resolve("computer.toml"));
    }

    @After
    public void tearDown() {
        config.close();
    }

    @Test
    public void testPlacedPluginGetsTheDeclaredDefaults() {
        Schema schema = new Schema(config, appSettings);
        schema.setCpuElement(new Point(100, 100), "cpu.jar", DESCRIPTOR);
        schema.save();

        PluginConfig cpu = config.getCPU().orElseThrow();
        assertEquals("Test", cpu.getPluginName());
        assertEquals("hello", cpu.getPluginSettings().get("text"));
        assertEquals(List.of("a.dsk", "b.dsk"), cpu.getPluginSettings().get("disks"));
    }

    @Test
    public void testSettingsChangeWhenTheSchemaIsSaved() {
        Config settings = Config.inMemory();
        settings.set("text", "old");
        config.setCPU(PluginConfig.create("cpu", PluginDescriptor.Type.CPU, "CPU", "cpu.jar", P.of(100, 100), settings));
        Schema schema = new Schema(config, appSettings);
        Element cpu = schema.getAllElements().get(0);

        cpu.getPluginSettings().set("text", "new");
        assertEquals("old", config.getCPU().orElseThrow().getPluginSettings().get("text"));

        schema.save();
        assertEquals("new", config.getCPU().orElseThrow().getPluginSettings().get("text"));
    }
}
