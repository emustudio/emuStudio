/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.plugin.PluginContext;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;

import static net.emustudio.emulib.application.ContextPool.DEFAULT_PORT;

/** Evaluates descriptor lookups using the context pool's registration and access rules. */
public final class ContextResolver {
    public enum Status {
        MATCH("Context match"),
        MISSING("Missing connection"),
        MISMATCH("Context mismatch"),
        AMBIGUOUS("Ambiguous context"),
        UNVERIFIED("Unverified");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static final class Node {
        public final String id;
        public final String title;
        public final Optional<List<PluginContext>> provides;

        public Node(String id, String title, Optional<PluginDescriptor> descriptor) {
            this.id = id;
            this.title = title;
            this.provides = descriptor.flatMap(PluginDescriptor::provides);
        }
    }

    public static final class Result {
        public final Status status;
        public final Node provider;
        public final String reason;
        public final String providerPort;
        private final boolean declaredRegistration;

        public Result(Status status, Node provider, String reason) {
            this(status, provider, reason, DEFAULT_PORT);
        }

        private Result(Status status, Node provider, String reason, String providerPort) {
            this(status, provider, reason, providerPort, false);
        }

        private Result(Status status, Node provider, String reason, String providerPort, boolean declaredRegistration) {
            this.status = status;
            this.provider = provider;
            this.reason = reason;
            this.providerPort = providerPort;
            this.declaredRegistration = declaredRegistration;
        }
    }

    private final List<Node> registrationOrder;
    private final BiPredicate<String, String> canAccess;
    private final List<PluginConnection> connections;

    public ContextResolver(List<Node> registrationOrder, BiPredicate<String, String> canAccess) {
        this(registrationOrder, canAccess, List.of());
    }

    public ContextResolver(List<Node> registrationOrder, BiPredicate<String, String> canAccess,
                           List<PluginConnection> connections) {
        this.registrationOrder = List.copyOf(registrationOrder);
        this.canAccess = canAccess;
        this.connections = List.copyOf(connections);
    }

    public Result lookup(String consumer, PluginContext requirement) {
        return requirement.port().map(port -> lookupNamed(consumer, port, requirement))
                .orElseGet(() -> lookupOrdinary(consumer, requirement, canAccess));
    }

    /** Evaluates a candidate if a wire from the consumer made it accessible. */
    public Result candidate(String consumer, PluginContext requirement, Node candidate) {
        if (candidate.provides.isEmpty()) {
            return new Result(Status.UNVERIFIED, candidate,
                    "Context registrations depend on runtime behavior or are unavailable.");
        }
        if (requirement.port().isPresent()) {
            return namedCandidate(requirement, candidate);
        }
        if (candidate.provides.get().stream().noneMatch(entry -> sameInterface(requirement, entry) && isDefault(entry))) {
            return new Result(Status.MISMATCH, candidate, candidate.title + " does not register "
                    + requirement.interfaceName() + " on its default port.");
        }
        Result result = lookupOrdinary(consumer, requirement,
                (from, to) -> canAccess.test(from, to) || (from.equals(consumer) && to.equals(candidate.id)));
        if (result.status == Status.UNVERIFIED || result.provider == candidate) {
            return result;
        }
        String reason = result.provider == null ? result.reason
                : "This lookup selects " + result.provider.title + ".";
        return new Result(Status.MISMATCH, candidate, reason);
    }

    private Result lookupOrdinary(String consumer, PluginContext requirement, BiPredicate<String, String> access) {
        for (Node node : registrationOrder) {
            if (!access.test(consumer, node.id)) {
                continue;
            }
            if (node.provides.isEmpty()) {
                return new Result(Status.UNVERIFIED, node,
                        "Registration availability depends on " + node.title + ".");
            }
            Optional<PluginContext> match = node.provides.get().stream()
                    .filter(entry -> sameInterface(requirement, entry) && isDefault(entry)).findFirst();
            if (match.isPresent()) {
                return checkTypes(requirement, match.get(), node);
            }
        }
        for (Node node : registrationOrder) {
            if (node.id.equals(consumer)) {
                if (node.provides.isEmpty()) {
                    return new Result(Status.UNVERIFIED, node, "Registration availability depends on " + node.title + ".");
                }
                return node.provides.get().stream()
                        .filter(entry -> sameInterface(requirement, entry) && isDefault(entry)).findFirst()
                        .map(entry -> checkTypes(requirement, entry, node))
                        .orElseGet(() -> new Result(Status.MISSING, null, "No connected plugin registers this context."));
            }
        }
        return new Result(Status.MISSING, null, "No connected plugin registers this context.");
    }

    private Result lookupNamed(String consumer, String port, PluginContext requirement) {
        List<Result> matches = new ArrayList<>();
        Result unresolved = null;
        for (PluginConnection connection : connections) {
            Optional<PluginConnection.Endpoint> target = connection.connectedPort(consumer, port);
            if (target.isEmpty()) {
                continue;
            }
            String providerId = target.get().pluginId;
            String providerPort = target.get().portId;
            if (matches.stream().anyMatch(match -> match.provider.id.equals(providerId)
                    && match.providerPort.equals(providerPort))) {
                continue;
            }
            Result result = checkEndpoint(requirement, providerId, providerPort);
            if (result.declaredRegistration) {
                matches.add(result);
            } else if (unresolved == null || result.status == Status.UNVERIFIED) {
                unresolved = result;
            }
        }
        if (matches.size() > 1) {
            return new Result(Status.AMBIGUOUS, null, "Port " + port + " matches "
                    + matches.stream().map(result -> result.provider.title + " · " + result.providerPort)
                    .collect(Collectors.joining(", ")) + ".");
        }
        if (unresolved != null && (matches.isEmpty() || unresolved.status == Status.UNVERIFIED)) {
            return unresolved;
        }
        return matches.isEmpty()
                ? new Result(Status.MISSING, null, "No accessible connection on port " + port + ".") : matches.get(0);
    }

    private Result checkEndpoint(PluginContext requirement, String providerId, String port) {
        Node node = registrationOrder.stream().filter(candidate -> candidate.id.equals(providerId)).findFirst().orElse(null);
        if (node == null) {
            return new Result(Status.MISSING, null, "Port " + port + " refers to a missing plugin " + providerId + ".", port);
        }
        if (node.provides.isEmpty()) {
            return new Result(Status.UNVERIFIED, node, node.title + " does not declare its context registrations.", port);
        }
        return node.provides.get().stream().filter(entry -> sameInterface(requirement, entry) && portId(entry).equals(port))
                .findFirst().map(entry -> checkTypes(requirement, entry, node))
                .orElseGet(() -> new Result(Status.MISMATCH, node, node.title + " does not register "
                        + requirement.interfaceName() + " on port " + port + ".", port));
    }

    private static Result namedCandidate(PluginContext requirement, Node candidate) {
        List<Result> matches = candidate.provides.orElseThrow().stream()
                .filter(entry -> sameInterface(requirement, entry))
                .map(entry -> checkTypes(requirement, entry, candidate))
                .filter(result -> result.status == Status.MATCH).collect(Collectors.toList());
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.size() > 1) {
            return new Result(Status.AMBIGUOUS, candidate, candidate.title + " has multiple compatible ports.");
        }
        return new Result(Status.MISMATCH, candidate, candidate.title + " has no compatible port.");
    }

    private static boolean isDefault(PluginContext context) {
        return DEFAULT_PORT.equals(portId(context));
    }

    private static String portId(PluginContext context) {
        return context.port().orElse(DEFAULT_PORT);
    }

    private static boolean sameInterface(PluginContext lookup, PluginContext registration) {
        return lookup.interfaceName().equals(registration.interfaceName());
    }

    private static Result checkTypes(PluginContext required, PluginContext provided, Node node) {
        List<String> expected = List.of(required.cellType(), required.readType(), required.writeType());
        List<String> actual = List.of(provided.cellType(), provided.readType(), provided.writeType());
        List<String> use = List.of("cell", "read", "write");
        boolean incomplete = false;
        for (int i = 0; i < expected.size(); i++) {
            String expectedType = expected.get(i);
            if (expectedType.isEmpty()) {
                continue;
            }
            String actualType = actual.get(i);
            if (actualType.isEmpty()) {
                incomplete = true;
            } else if (!expectedType.equals(actualType)) {
                return new Result(Status.MISMATCH, node, node.title + " supplies " + actualType
                        + " as the " + use.get(i) + " type. The lookup needs " + expectedType + ".", portId(provided), true);
            }
        }
        return incomplete ? new Result(Status.UNVERIFIED, node,
                node.title + " does not declare every requested data type.", portId(provided), true)
                : new Result(Status.MATCH, node, "Resolves to " + node.title + ".", portId(provided), true);
    }
}
