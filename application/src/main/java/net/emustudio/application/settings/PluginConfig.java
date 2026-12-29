/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.nio.file.Path;
import java.util.Objects;

import static net.emustudio.application.settings.ConfigFiles.getAbsolutePluginPath;

public class PluginConfig {
    private final Config config;

    public PluginConfig(Config config) {
        this.config = Objects.requireNonNull(config);
    }

    public static PluginConfig create(String id, PluginDescriptor.Type pluginType, String pluginName, String pluginFile,
                                      SchemaPoint schemaLocation, Config pluginSettings) {
        Config config = Config.inMemory();
        config.set("id", id);
        config.set("type", pluginType.toString());
        config.set("name", pluginName);
        config.set("path", pluginFile);
        config.set("schemaPoint", schemaLocation.toString());
        config.set("settings", pluginSettings);

        return new PluginConfig(config);
    }

    public String getPluginId() {
        return config.get("id");
    }

    public PluginDescriptor.Type getPluginType() {
        String pluginType = config.get("type");
        return PluginDescriptor.Type.valueOf(pluginType);
    }

    public String getPluginName() {
        return config.get("name");
    }

    public String getPluginFile() {
        return config.get("path");
    }

    void setPluginFile(String pluginFile) {
        config.set("path", pluginFile);
    }

    public Path getPluginPath() {
        return getAbsolutePluginPath(getPluginFile(), getPluginType());
    }

    public SchemaPoint getSchemaPoint() throws NumberFormatException {
        if (!config.contains("schemaPoint")) {
            config.set("schemaPoint", "0,0");
        }

        String schemaPointStr = config.get("schemaPoint");
        return SchemaPoint.parse(schemaPointStr);
    }

    public void setSchemaPoint(SchemaPoint point) {
        config.set("schemaPoint", point.toString());
    }

    /**
     * @return width of the plugin box set by the user; 0 if it is not set
     */
    public int getSchemaWidth() {
        return config.getIntOrElse("schemaWidth", 0);
    }

    /**
     * @return height of the plugin box set by the user; 0 if it is not set
     */
    public int getSchemaHeight() {
        return config.getIntOrElse("schemaHeight", 0);
    }

    public void setSchemaSize(int width, int height) {
        config.set("schemaWidth", width);
        config.set("schemaHeight", height);
    }

    public Config getPluginSettings() {
        if (!config.contains("settings")) {
            config.set("settings", config.createSubConfig());
        }
        return config.get("settings");
    }

    /**
     * @return copy which shares nothing with this configuration
     */
    public PluginConfig copy() {
        Config copy = Config.copy(config);
        copy.set("settings", Config.copy(getPluginSettings()));
        return new PluginConfig(copy);
    }

    public Config getConfig() {
        return config;
    }
}
