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

/**
 * This class represents a compiler element. It is used in the abstract schema
 * editor. It corresponds to a compiler object that will be used in the emulated
 * computer.
 */
public class CompilerElement extends Element {
    private final static Color BACK_COLOR = new Color(0xeeefff);

    public CompilerElement(P schemaPoint, String pluginName, String pluginFileName, Config pluginSettings) {
        super(
                BACK_COLOR, schemaPoint, UUID.randomUUID().toString(), PluginDescriptor.Type.COMPILER, pluginName, pluginFileName,
                pluginSettings
        );
    }

    public CompilerElement(PluginConfig config, Function<P, P> searchGridPoint) {
        super(
                BACK_COLOR, searchGridPoint.apply(P.of(config.getSchemaPoint())), config.getPluginId(), PluginDescriptor.Type.COMPILER,
                config.getPluginName(), config.getPluginFile(), config.getPluginSettings()
        );
    }
}
