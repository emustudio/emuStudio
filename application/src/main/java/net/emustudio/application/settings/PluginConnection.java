/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.application.ContextPool;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import static net.emustudio.emulib.application.ContextPool.DEFAULT_PORT;

public class PluginConnection {

    private final Config config;

    public PluginConnection(Config config) {
        this.config = Objects.requireNonNull(config);
    }

    public static PluginConnection create(String fromPluginId, String toPluginId, boolean bidirectional, List<SchemaPoint> schemaPoints) {
        return create(fromPluginId, toPluginId, bidirectional, schemaPoints, DEFAULT_PORT, DEFAULT_PORT);
    }

    public static PluginConnection create(String fromPluginId, String toPluginId, boolean bidirectional,
                                          List<SchemaPoint> schemaPoints, String fromPort, String toPort) {
        Config config = Config.inMemory();
        config.set("from", Objects.requireNonNull(fromPluginId));
        config.set("to", Objects.requireNonNull(toPluginId));
        config.set("bidirectional", bidirectional);
        config.set("points", schemaPoints.stream().map(SchemaPoint::toString).collect(Collectors.toList()));
        setPort(config, "from_port", fromPort);
        setPort(config, "to_port", toPort);
        return new PluginConnection(config);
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

    public static boolean allowsLookup(String from, String to, boolean bidirectional, String requester, String provider) {
        return (from.equals(requester) && to.equals(provider))
                || (bidirectional && from.equals(provider) && to.equals(requester));
    }

    public List<SchemaPoint> getSchemaPoints() {
        List<String> points = config.get("points");
        return points.stream().map(SchemaPoint::parse).collect(Collectors.toList());
    }

    public String getFromPort() {
        return getPort("from_port");
    }

    public String getToPort() {
        return getPort("to_port");
    }

    public boolean hasConfiguredPorts() {
        return config.contains("from_port") || config.contains("to_port");
    }

    public boolean isOrdinary() {
        return DEFAULT_PORT.equals(getFromPort()) && DEFAULT_PORT.equals(getToPort());
    }

    public boolean allowsOrdinaryLookup(String requester, String provider) {
        return isOrdinary() && allowsLookup(requester, provider);
    }

    boolean allowsLookup(String requester, String provider) {
        return allowsLookup(getFromPluginId(), getToPluginId(), isBidirectional(), requester, provider);
    }

    public Optional<Endpoint> connectedPort(String requester, String localPort) {
        if (getFromPluginId().equals(requester) && getFromPort().equals(localPort)) {
            return Optional.of(new Endpoint(getToPluginId(), getToPort()));
        }
        if (isBidirectional() && getToPluginId().equals(requester) && getToPort().equals(localPort)) {
            return Optional.of(new Endpoint(getFromPluginId(), getFromPort()));
        }
        return Optional.empty();
    }

    private String getPort(String field) {
        Object value = config.get(field);
        if (value == null) {
            return DEFAULT_PORT;
        }
        if (!(value instanceof String)) {
            throw new IllegalArgumentException("Expected a text context port ID for " + field);
        }
        return ContextPool.requirePortId((String) value);
    }

    private static void setPort(Config config, String field, String id) {
        if (!DEFAULT_PORT.equals(ContextPool.requirePortId(id))) {
            config.set(field, id);
        }
    }

    public static final class Endpoint {
        public final String pluginId;
        public final String portId;

        private Endpoint(String pluginId, String portId) {
            this.pluginId = pluginId;
            this.portId = portId;
        }
    }

    public Config getConfig() {
        return config;
    }
}
