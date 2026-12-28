/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.elements;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.schema.P;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.awt.*;
import java.util.UUID;
import java.util.function.Function;

public class CpuElement extends Element {
    private final static Color BACK_COLOR = new Color(0xffeeee);

    public CpuElement(P schemaPoint, String pluginName, String pluginFileName, Config pluginSettings) {
        super(
                BACK_COLOR, schemaPoint, UUID.randomUUID().toString(), PluginDescriptor.Type.CPU, pluginName, pluginFileName,
                pluginSettings
        );
    }

    public CpuElement(PluginConfig config, Function<P, P> searchGridPoint) {
        super(
                BACK_COLOR, searchGridPoint.apply(P.of(config.getSchemaPoint())), config.getPluginId(), PluginDescriptor.Type.CPU,
                config.getPluginName(), config.getPluginFile(), config.getPluginSettings()
        );
    }
}

