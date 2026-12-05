/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.elements;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.components.P;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;

import java.util.UUID;

public class DeviceElement extends Element {
    public DeviceElement(P schemaPoint, String pluginName, String pluginFileName) {
        super(
                schemaPoint, UUID.randomUUID().toString(), PLUGIN_TYPE.DEVICE, pluginName, pluginFileName,
                Config.inMemory()
        );
    }

    public DeviceElement(PluginConfig config) {
        super(config);
    }
}
