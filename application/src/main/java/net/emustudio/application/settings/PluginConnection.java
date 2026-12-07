/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.UnmodifiableConfig;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

public class PluginConnection {

    private final Config config;

    public PluginConnection(Config config) {
        this.config = Objects.requireNonNull(config);
    }

    public static PluginConnection create(String fromPluginId, String toPluginId, boolean bidirectional, List<SchemaPoint> schemaPoints) {
        return create(fromPluginId, toPluginId, bidirectional, schemaPoints, List.of());
    }

    public static PluginConnection create(String fromPluginId, String toPluginId, boolean bidirectional,
                                          List<SchemaPoint> schemaPoints, List<ContextBinding> bindings) {
        Config config = Config.inMemory();
        config.set("from", Objects.requireNonNull(fromPluginId));
        config.set("to", Objects.requireNonNull(toPluginId));
        config.set("bidirectional", bidirectional);
        config.set("points", schemaPoints.stream().map(SchemaPoint::toString).collect(Collectors.toList()));
        if (!bindings.isEmpty()) {
            config.set("context_bindings", bindings.stream().map(ContextBinding::toConfig).collect(Collectors.toList()));
        }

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

    public List<ContextBinding> getContextBindings() {
        Object bindings = config.get("context_bindings");
        if (bindings == null) {
            return List.of();
        }
        if (!(bindings instanceof List<?>)) {
            throw new IllegalArgumentException("Expected context_bindings to be a list of tables");
        }
        return ((List<?>) bindings).stream().map(ContextBinding::fromConfig).collect(Collectors.toList());
    }

    public static Optional<ContextTarget<String>> findContextTarget(List<PluginConnection> connections, String requester,
                                                                    String interfaceName, int requiredIndex) {
        if (requiredIndex < 0) {
            return Optional.empty();
        }
        ContextTarget<String> target = null;
        for (PluginConnection connection : connections) {
            String from = connection.getFromPluginId();
            String to = connection.getToPluginId();
            if (!requester.equals(from) && !requester.equals(to)) {
                continue;
            }
            for (ContextBinding binding : connection.getContextBindings()) {
                String consumer = binding.requesterIsFrom ? from : to;
                if (!requester.equals(consumer) || !interfaceName.equals(binding.interfaceName)
                        || requiredIndex != binding.requiredIndex) {
                    continue;
                }
                String provider = binding.requesterIsFrom ? to : from;
                String lookup = requester + " requesting " + interfaceName + " at index " + requiredIndex;
                if (!allowsLookup(from, to, connection.isBidirectional(), requester, provider)) {
                    throw new IllegalArgumentException("Connection direction blocks context binding for " + lookup);
                }
                if (target != null) {
                    throw new IllegalArgumentException("Multiple context bindings for " + lookup);
                }
                target = new ContextTarget<>(provider, binding.providedIndex);
            }
        }
        return Optional.ofNullable(target);
    }

    public static final class ContextBinding {
        private final boolean requesterIsFrom;
        private final String interfaceName;
        private final int requiredIndex;
        private final int providedIndex;

        private ContextBinding(boolean requesterIsFrom, String interfaceName, int requiredIndex, int providedIndex) {
            this.requesterIsFrom = requesterIsFrom;
            this.interfaceName = interfaceName;
            this.requiredIndex = requiredIndex;
            this.providedIndex = providedIndex;
        }

        private static ContextBinding fromConfig(Object entry) {
            if (!(entry instanceof UnmodifiableConfig)) {
                throw new IllegalArgumentException("Expected a context binding table");
            }
            UnmodifiableConfig config = (UnmodifiableConfig) entry;
            Object requester = config.get("requester");
            if (!"from".equals(requester) && !"to".equals(requester)) {
                throw new IllegalArgumentException("Context binding requester must be 'from' or 'to'");
            }
            Object interfaceName = config.get("interface");
            if (!(interfaceName instanceof String) || ((String) interfaceName).isBlank()) {
                throw new IllegalArgumentException("Context binding requires an interface name");
            }
            return new ContextBinding("from".equals(requester), (String) interfaceName,
                    readIndex(config, "required_index"), readIndex(config, "provided_index"));
        }

        private static int readIndex(UnmodifiableConfig config, String key) {
            Object value = config.get(key);
            if (!(value instanceof Integer || value instanceof Long)
                    || ((Number) value).longValue() < 0 || ((Number) value).longValue() > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Context binding " + key + " must be a nonnegative integer");
            }
            return ((Number) value).intValue();
        }

        private Config toConfig() {
            Config config = Config.inMemory();
            config.set("requester", requesterIsFrom ? "from" : "to");
            config.set("interface", interfaceName);
            config.set("required_index", requiredIndex);
            config.set("provided_index", providedIndex);
            return config;
        }
    }

    public static final class ContextTarget<ID> {
        public final ID providerId;
        public final int providedIndex;

        public ContextTarget(ID providerId, int providedIndex) {
            this.providerId = providerId;
            this.providedIndex = providedIndex;
        }
    }

    public Config getConfig() {
        return config;
    }
}
