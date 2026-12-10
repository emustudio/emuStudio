/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.UnmodifiableConfig;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static net.emustudio.emulib.application.ContextPool.DEFAULT_PORT;

/** Converts the saved RAM and RASP tape assignments before device order can change. */
final class TapeConnectionMigration {
    private static final String BINDINGS = "context_bindings";
    private static final String TAPE_INTERFACE = "net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext";

    private TapeConnectionMigration() {
    }

    static List<PluginConnection> migrate(ComputerConfig computer, List<PluginConnection> connections) {
        PluginConfig cpu = computer.getCPU().orElse(null);
        List<String> roles = cpu == null ? List.of() : roles(jarName(cpu));
        if (roles.isEmpty()) {
            if (connections.stream().anyMatch(TapeConnectionMigration::hasBindings)) {
                throw new IllegalArgumentException("Numeric context bindings cannot be mapped to known tape ports");
            }
            return connections;
        }

        String cpuId = cpu.getPluginId();
        List<String> tapes = tapeIds(computer.getDevices());
        Set<String> explicit = roles.stream().filter(role -> connections.stream().anyMatch(connection ->
                connection.connectedPort(cpuId, role).filter(peer ->
                        tapes.contains(peer.pluginId) && DEFAULT_PORT.equals(peer.portId)).isPresent()))
                .collect(Collectors.toSet());
        boolean namedIntent = connections.stream().anyMatch(connection -> hasNamedTapeEndpoint(connection, cpuId, roles, tapes));
        Map<String, PluginConnection> legacy = new HashMap<>();

        for (PluginConnection connection : connections) {
            if (hasBindings(connection)) {
                readBindings(connection, cpuId, roles, tapes, explicit, legacy);
            }
        }

        if (!namedIntent) {
            for (int index = 0; index < Math.min(roles.size(), tapes.size()); index++) {
                String role = roles.get(index);
                if (!legacy.containsKey(role)) {
                    String tape = tapes.get(index);
                    connections.stream().filter(PluginConnection::isOrdinary)
                            .filter(connection -> allowsLookup(connection, cpuId, tape)).findFirst()
                            .ifPresent(connection -> legacy.put(role, connection));
                }
            }
        }
        if (legacy.isEmpty() && connections.stream().noneMatch(TapeConnectionMigration::hasBindings)) {
            return connections;
        }

        List<PluginConnection> migrated = new ArrayList<>();
        for (PluginConnection connection : connections) {
            List<String> assigned = roles.stream().filter(role -> legacy.get(role) == connection).collect(Collectors.toList());
            if (assigned.isEmpty() || !connection.isOrdinary()) {
                migrated.add(withoutBindings(connection));
            }
            for (String role : assigned) {
                boolean fromCpu = cpuId.equals(connection.getFromPluginId());
                migrated.add(PluginConnection.create(connection.getFromPluginId(), connection.getToPluginId(),
                        connection.isBidirectional(), connection.getSchemaPoints(),
                        fromCpu ? role : DEFAULT_PORT, fromCpu ? DEFAULT_PORT : role));
            }
        }
        return migrated;
    }

    static List<PluginConnection> preserveExplicitDefaults(PluginConfig cpu, List<PluginConfig> devices,
                                                          List<PluginConnection> connections) {
        if (cpu == null) {
            return connections;
        }
        List<String> roles = roles(jarName(cpu));
        if (roles.isEmpty()) {
            return connections;
        }
        String cpuId = cpu.getPluginId();
        List<String> tapes = tapeIds(devices);
        if (connections.stream().anyMatch(connection -> hasNamedTapeEndpoint(connection, cpuId, roles, tapes))) {
            return connections;
        }
        for (int index = 0; index < connections.size(); index++) {
            PluginConnection connection = connections.get(index);
            boolean cpuIsFrom = cpuId.equals(connection.getFromPluginId()) && tapes.contains(connection.getToPluginId());
            boolean cpuIsTo = cpuId.equals(connection.getToPluginId()) && tapes.contains(connection.getFromPluginId());
            if (cpuIsFrom || cpuIsTo) {
                // A saved default endpoint keeps this schema from being mistaken for an implicit tape configuration.
                Config updated = Config.copy(connection.getConfig());
                updated.set(cpuIsFrom ? "from_port" : "to_port", DEFAULT_PORT);
                List<PluginConnection> saved = new ArrayList<>(connections);
                saved.set(index, new PluginConnection(updated));
                return saved;
            }
        }
        return connections;
    }

    private static List<String> tapeIds(List<PluginConfig> devices) {
        return devices.stream().filter(device -> "abstract-tape.jar".equals(jarName(device)))
                .map(PluginConfig::getPluginId).collect(Collectors.toList());
    }

    private static List<String> roles(String cpuFile) {
        switch (cpuFile) {
            case "ram-cpu.jar": return List.of("storage", "input", "output");
            case "rasp-cpu.jar": return List.of("input", "output");
            default: return List.of();
        }
    }

    private static String jarName(PluginConfig plugin) {
        return Path.of(plugin.getPluginFile()).getFileName().toString();
    }

    private static boolean hasNamedTapeEndpoint(PluginConnection connection, String cpuId, List<String> roles,
                                                List<String> tapes) {
        if (!connection.hasConfiguredPorts()) {
            return false;
        }
        if (cpuId.equals(connection.getFromPluginId())) {
            return roles.contains(connection.getFromPort()) || tapes.contains(connection.getToPluginId());
        }
        if (cpuId.equals(connection.getToPluginId())) {
            return roles.contains(connection.getToPort()) || tapes.contains(connection.getFromPluginId());
        }
        return false;
    }

    private static void readBindings(PluginConnection connection, String cpuId, List<String> roles, List<String> tapes,
                                     Set<String> explicit, Map<String, PluginConnection> legacy) {
        Object bindings = connection.getConfig().get(BINDINGS);
        if (!(bindings instanceof List<?>)) {
            throw new IllegalArgumentException("Expected context_bindings to be a list of tables");
        }
        String from = connection.getFromPluginId();
        String to = connection.getToPluginId();
        for (Object value : (List<?>) bindings) {
            if (!(value instanceof UnmodifiableConfig)) {
                throw new IllegalArgumentException("Expected a numeric context binding table");
            }
            UnmodifiableConfig binding = (UnmodifiableConfig) value;
            Object requester = binding.get("requester");
            boolean fromRequester = "from".equals(requester);
            if (!fromRequester && !"to".equals(requester)) {
                throw new IllegalArgumentException("Context binding requester must be 'from' or 'to'");
            }
            String consumer = fromRequester ? from : to;
            String provider = fromRequester ? to : from;
            int index = readIndex(binding, "required_index");
            if (!cpuId.equals(consumer) || !TAPE_INTERFACE.equals(binding.get("interface")) || index >= roles.size()) {
                throw new IllegalArgumentException("Numeric context binding does not identify a tape role on " + consumer);
            }
            String role = roles.get(index);
            if (!tapes.contains(provider) || readIndex(binding, "provided_index") != 0
                    || !allowsLookup(connection, consumer, provider)) {
                throw new IllegalArgumentException("Cannot migrate tape port " + role + " from " + consumer + " to " + provider);
            }
            if (explicit.contains(role)) {
                continue;
            }
            if (legacy.putIfAbsent(role, connection) != null) {
                throw new IllegalArgumentException("Multiple numeric context bindings for tape port " + role + " on " + consumer);
            }
        }
    }

    private static int readIndex(UnmodifiableConfig binding, String key) {
        Object value = binding.get(key);
        if (!(value instanceof Integer || value instanceof Long)
                || ((Number) value).longValue() < 0 || ((Number) value).longValue() > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Context binding " + key + " must be a nonnegative integer");
        }
        return ((Number) value).intValue();
    }

    private static boolean allowsLookup(PluginConnection connection, String consumer, String provider) {
        return PluginConnection.allowsLookup(connection.getFromPluginId(), connection.getToPluginId(),
                connection.isBidirectional(), consumer, provider);
    }

    private static boolean hasBindings(PluginConnection connection) {
        return connection.getConfig().contains(BINDINGS);
    }

    private static PluginConnection withoutBindings(PluginConnection connection) {
        if (!hasBindings(connection)) {
            return connection;
        }
        Config config = Config.copy(connection.getConfig());
        config.remove(BINDINGS);
        return new PluginConnection(config);
    }
}
