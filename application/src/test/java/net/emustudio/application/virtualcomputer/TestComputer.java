/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds a virtual computer from constructed plugins, numbered from 1 in argument order.
 */
public final class TestComputer {
    private TestComputer() {
    }

    public static VirtualComputer of(ComputerConfig config, Entry... plugins) {
        Map<Long, VirtualComputer.PluginMeta> metas = new LinkedHashMap<>();
        for (Entry plugin : plugins) {
            PluginConfig pluginConfig = PluginConfig.create(plugin.configId, typeOf(plugin.instance), plugin.configId,
                    "/tmp/" + plugin.configId + ".jar", SchemaPoint.of(0, 0), Config.inMemory());
            metas.put(metas.size() + 1L,
                    new VirtualComputer.PluginMeta(PluginSettings.UNAVAILABLE, plugin.instance, pluginConfig, null));
        }
        return new VirtualComputer(config, metas);
    }

    public static Entry plugin(String configId, Plugin instance) {
        return new Entry(configId, instance);
    }

    private static PLUGIN_TYPE typeOf(Plugin plugin) {
        if (plugin instanceof Compiler) return PLUGIN_TYPE.COMPILER;
        if (plugin instanceof CPU) return PLUGIN_TYPE.CPU;
        if (plugin instanceof Memory) return PLUGIN_TYPE.MEMORY;
        if (plugin instanceof Device) return PLUGIN_TYPE.DEVICE;
        throw new IllegalArgumentException("Unknown plugin type: " + plugin);
    }

    public static final class Entry {
        private final String configId;
        private final Plugin instance;

        private Entry(String configId, Plugin instance) {
            this.configId = configId;
            this.instance = instance;
        }
    }
}
