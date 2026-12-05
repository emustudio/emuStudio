/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.elements;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.components.P;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;

import java.util.UUID;

/**
 * This class represents a compiler element. It is used in the abstract schema
 * editor. It corresponds to a compiler object that will be used in the emulated
 * computer.
 */
public class CompilerElement extends Element {
    public CompilerElement(P schemaPoint, String pluginName, String pluginFileName) {
        super(
                schemaPoint, UUID.randomUUID().toString(), PLUGIN_TYPE.COMPILER, pluginName, pluginFileName,
                Config.inMemory()
        );
    }

    public CompilerElement(PluginConfig config) {
        super(config);
    }
}
