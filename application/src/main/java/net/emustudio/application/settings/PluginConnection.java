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
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.plugin.ContextDescriptor;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Connection of two plugins in a computer configuration.
 * <p>
 * The plugin at the "from" end can look up contexts of the plugin at the "to" end. A bidirectional connection works
 * both ways. Each end has a context ID, stored in {@code from_port} and {@code to_port}. A missing key means
 * {@value ContextDescriptor#DEFAULT_ID}.
 */
public class PluginConnection {
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9-]{0,31}");
    private static final String FROM_PORT = "from_port";
    private static final String TO_PORT = "to_port";

    private final Config config;

    public PluginConnection(Config config) {
        this.config = Objects.requireNonNull(config);
    }

    public static PluginConnection create(String fromPluginId, String toPluginId, boolean bidirectional, List<SchemaPoint> schemaPoints) {
        return create(
                fromPluginId, toPluginId, bidirectional, schemaPoints, ContextDescriptor.DEFAULT_ID, ContextDescriptor.DEFAULT_ID
        );
    }

    /**
     * Creates a connection.
     *
     * @param fromPluginId  plugin at the "from" end
     * @param toPluginId    plugin at the "to" end
     * @param bidirectional whether the plugin at the "to" end can look up contexts of the other one
     * @param schemaPoints  points of the line in the schema
     * @param fromPort      context ID at the "from" end
     * @param toPort        context ID at the "to" end
     * @return connection
     * @throws IllegalArgumentException if an ID is not valid, see {@link #requireValidId(String)}
     */
    public static PluginConnection create(String fromPluginId, String toPluginId, boolean bidirectional,
                                          List<SchemaPoint> schemaPoints, String fromPort, String toPort) {
        Config config = Config.inMemory();
        config.set("from", Objects.requireNonNull(fromPluginId));
        config.set("to", Objects.requireNonNull(toPluginId));
        config.set("bidirectional", bidirectional);
        config.set("points", schemaPoints.stream().map(SchemaPoint::toString).collect(Collectors.toList()));
        setPort(config, FROM_PORT, fromPort);
        setPort(config, TO_PORT, toPort);
        return new PluginConnection(config);
    }

    /**
     * Tells whether a text can be the context ID at an end of a connection.
     *
     * @param id ID
     * @return true if it has up to 32 lowercase letters, digits or hyphens and starts with a letter
     */
    public static boolean isValidId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    /**
     * Checks the context ID at an end of a connection.
     *
     * @param id ID
     * @return the ID
     * @throws IllegalArgumentException if the ID is not valid
     */
    public static String requireValidId(String id) {
        if (!isValidId(id)) {
            throw new IllegalArgumentException(
                    "Invalid connection ID '" + id + "'. Use up to 32 lowercase letters, digits or hyphens, starting with a letter."
            );
        }
        return id;
    }

    private static void setPort(Config config, String key, String id) {
        if (!ContextDescriptor.DEFAULT_ID.equals(requireValidId(id))) {
            config.set(key, id);
        }
    }

    public String getFromPluginId() {
        return config.get("from");
    }

    public String getToPluginId() {
        return config.get("to");
    }

    public boolean isBidirectional() {
        return config.get("bidirectional");
    }

    public List<SchemaPoint> getSchemaPoints() {
        List<String> points = config.get("points");
        return points.stream().map(SchemaPoint::parse).collect(Collectors.toList());
    }

    /**
     * @return context ID at the "from" end
     * @throws IllegalArgumentException if the configuration contains an invalid ID
     */
    public String getFromPort() {
        return getPort(FROM_PORT);
    }

    /**
     * @return context ID at the "to" end
     * @throws IllegalArgumentException if the configuration contains an invalid ID
     */
    public String getToPort() {
        return getPort(TO_PORT);
    }

    private String getPort(String key) {
        Object id = config.get(key);
        if (id == null) {
            return ContextDescriptor.DEFAULT_ID;
        }
        if (!(id instanceof String)) {
            throw new IllegalArgumentException("Connection ID " + key + " must be a text, but it is " + id);
        }
        return requireValidId((String) id);
    }

    public Config getConfig() {
        return config;
    }
}
