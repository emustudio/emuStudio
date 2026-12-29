/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Test;

import java.io.File;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PluginConfigTest {

    @Test
    public void testAbsolutePathInPluginConfigWontBeRelativized() {
        PluginConfig config = PluginConfig.create(
                "xx", PluginDescriptor.Type.CPU, "myName", System.getProperty("user.dir") + File.separator + "path.jar",
                SchemaPoint.of(0, 0), Config.inMemory()
        );
        assertEquals(Path.of(System.getProperty("user.dir") + File.separator + "path.jar"), config.getPluginPath());
    }

    @Test
    public void testRelativePathInPluginConfigWillBeRelativized() {
        PluginConfig config = PluginConfig.create(
                "xx", PluginDescriptor.Type.CPU, "myName", "relativepath.jar", SchemaPoint.of(0, 0), Config.inMemory()
        );
        assertEquals(Path.of(System.getProperty("user.dir"), "cpu", "relativepath.jar"), config.getPluginPath());
    }

    @Test
    public void testCopyKeepsEverythingAndSharesNothing() {
        PluginConfig config = PluginConfig.create(
                "xx", PluginDescriptor.Type.DEVICE, "myName", "a.jar", SchemaPoint.of(1, 2), Config.inMemory()
        );
        config.getPluginSettings().set("port", 1);
        new WindowOptions(config.getConfig()).setAlwaysOnTop(true);

        PluginConfig copy = config.copy();
        config.getPluginSettings().set("port", 2);
        config.setSchemaSize(3, 4);

        assertEquals(1, (int) copy.getPluginSettings().get("port"));
        assertEquals(0, copy.getSchemaWidth());
        assertTrue(new WindowOptions(copy.getConfig()).isAlwaysOnTop());
    }
}
